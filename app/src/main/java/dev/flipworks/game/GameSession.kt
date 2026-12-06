package dev.flipworks.game

import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.MutableState
import androidx.core.content.ContextCompat
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hand.HandPose
import com.pico.spatial.tracking.hand.HandTrackingProvider
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import dev.flipworks.audio.Music
import dev.flipworks.audio.Sfx
import dev.flipworks.audio.Sound
import dev.flipworks.render.Assets
import dev.flipworks.render.Gpu
import dev.flipworks.render.RendererCalls
import dev.flipworks.render.RoomView
import dev.flipworks.render.TableView
import dev.flipworks.sim.Ability
import dev.flipworks.sim.Autoplayer
import dev.flipworks.sim.Event
import dev.flipworks.sim.Num
import dev.flipworks.sim.Pose
import dev.flipworks.sim.Skill
import dev.flipworks.sim.Source
import dev.flipworks.sim.Table
import dev.flipworks.sim.Tier
import dev.flipworks.sim.Upgrade
import dev.flipworks.sim.BottleSize
import dev.flipworks.sim.Vec3
import dev.flipworks.sim.Workshop
import dev.flipworks.sim.distanceXZ
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Systems are created by reflection with no arguments, so the live session is reached here. */
object ActiveSession {
    @Volatile var current: GameSession? = null
}

/** Drives the game once per rendered frame. */
class GameFrameSystem : System() {
    override fun update(context: SceneUpdateContext) {
        ActiveSession.current?.frame(context.deltaTime)
    }
}

/**
 * One launch of the game: the workshop simulation, the room and table views, input, sound, saving
 * and the panels' model. Everything that touches the simulation or entities runs on the frame loop;
 * calls from the UI thread are queued with [post].
 */
class GameSession(private val context: Context, val root: Entity, private val ui: MutableState<UiModel>) : GameActions, AutoCloseable {
    private val store = SaveStore(context)
    var shop = Workshop(store.load())
        private set

    private val gpu = Gpu()

    /** Table space: the origin is the middle of the tabletop, +Z points at the player. */
    val table = Entity().apply { setName("table") }
    private val assets: Assets
    val room: RoomView
    private val view: TableView
    private val sfx = Sfx(context)
    private val music = Music()
    private val hmd = HMDTrackingProvider()
    private val hands = HandTrackingProvider()
    private var handsStarted = false
    private val commands = ConcurrentLinkedQueue<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    private val random = Random.Default

    var hud: Entity? = null
    var shopPanel: Entity? = null
    var powersPanel: Entity? = null
    var menuPanel: Entity? = null

    /** Launches open on the title screen, with the run frozen until the player starts. */
    var screen = Screen.TITLE
        private set(value) {
            field = value
            panelsDirty = true
        }

    /** Panels are only moved when something moves them: placing the table, a screen, the menu following. */
    private var panelsDirty = true

    /** The model the panels were last given; an equal one is not sent again. */
    private var published = UiModel()

    /** The screen the settings were opened from. */
    private var settingsFrom = Screen.PLAY

    /** Offline earnings paid at launch, shown on the title screen. */
    private var offline = 0.0

    private var time = 0f

    /** Frames since the last debug state line, for its frame rate. */
    private var frames = 0
    private var frameSeconds = 0f
    private var simNanos = 0L
    private var viewNanos = 0L
    private var busyNanos = 0L

    /** Frames that took long enough to miss a display refresh, and the longest, since the last state line. */
    private var longFrames = 0
    private var worstFrame = 0f
    private var placed = false
    private var tableOrigin = Vec3(0f, DEFAULT_EYE - EYE_ABOVE_TABLE, -TABLE_DISTANCE)
    private var tableYaw = 0f

    /** Where the table would stand for the eyes it was placed for, before the player's raise. */
    private var naturalTop = DEFAULT_EYE - EYE_ABOVE_TABLE

    /** Eye height above the tabletop when it was placed; panels hang at heights relative to it. */
    private var eyeOverTable = EYE_ABOVE_TABLE
    private var waitedForHead = 0f
    private var headScene = Vec3(0f, DEFAULT_EYE, 0f)
    private var headTable = Vec3(0f, EYE_ABOVE_TABLE, TABLE_DISTANCE)

    /**
     * Where billboards and helpers face. A head is never still, and turning them all after every
     * small movement would re-send each one to the renderer every frame and make them shimmer, so
     * this trails the head only once the player has really moved.
     */
    private var viewHead = Vec3(0f, EYE_ABOVE_TABLE, TABLE_DISTANCE)
    private var viewHeadMoving = false

    /** Which way the player faces, in the scene root; null while looking nearly straight up or down. */
    private var gaze: Float? = null

    /** The heading the title and settings menu stands at, from [menuFrom]. */
    private var menuYaw = 0f
    private var menuFrom = Vec3(0f, DEFAULT_EYE, 0f)
    private var menuFollowing = false
    private var lookedAway = 0f

    private var ringAt: Vec3? = null
    private var pointerSeen = -10f
    private var releaseAfterFrame = false
    private val palms = ArrayList<Vec3>()
    private val lastPalm = HashMap<Int, Vec3>()
    private val debugPalms = ArrayList<Vec3>()

    /** A debug PRESS holds until RELEASE, however long no pointer events arrive. */
    private var debugHold = false

    private val toasts = ArrayDeque<String>()
    private var toast: String? = null
    private var toastTimer = 0f
    private var publishTimer = 0f
    private var saveTimer = SAVE_INTERVAL
    private var permissionTimer = 0f
    private var logTimer = 0f

    var timeScale = 1f
    var auto: Autoplayer? = null

    init {
        root.addChild(table)
        gpu.ambient = AMBIENT
        assets = Assets(gpu)
        room = RoomView(gpu, table)
        view = TableView(assets, table)
        runCatching { hmd.start() }.onFailure { Log.w(TAG, "HMD tracking unavailable", it) }
        applySettings()
        welcomeBack()
        Log.i(TAG, "session ready: ${shop.bottles.size} bottles, ${shop.bots.size} bots, money=${shop.ledger.money}")
    }

    private fun welcomeBack() {
        val now = java.lang.System.currentTimeMillis()
        offline = shop.payOffline(now)
        shop.ledger.savedAt = now
    }

    // ---------------------------------------------------------------- frame loop

    fun frame(rawDt: Float) {
        val start = java.lang.System.nanoTime()
        val dt = rawDt.coerceIn(0f, MAX_STEP)
        time += dt
        frames++
        frameSeconds += rawDt
        if (rawDt > LONG_FRAME) longFrames++
        if (rawDt > worstFrame) worstFrame = rawDt
        while (true) commands.poll()?.invoke() ?: break
        readHead(dt)
        checkPermissions(dt)
        readHands(dt)
        val ring = currentRing()
        val autoplayer = auto
        if (autoplayer == null) {
            shop.ringAt = ring
            shop.palms.clear()
            shop.palms.addAll(palms)
        }
        val steps = ceil(timeScale.coerceAtLeast(0f)).toInt().coerceAtLeast(1)
        val step = dt * timeScale / steps
        val t0 = java.lang.System.nanoTime()
        // The workshop runs during play and behind settings opened from play, but not before the game starts.
        val running = screen == Screen.PLAY || (screen == Screen.SETTINGS && settingsFrom == Screen.PLAY)
        if (running) {
            repeat(steps) {
                autoplayer?.update(step)
                shop.update(step)
            }
        }
        val t1 = java.lang.System.nanoTime()
        simNanos += t1 - t0
        if (releaseAfterFrame) {
            releaseAfterFrame = false
            shop.pressed = false
        }
        react()
        room.showRecycler(shop.ledger.recycler)
        view.head = steadyHead(dt)
        view.tableHeight = room.height
        val t2 = java.lang.System.nanoTime()
        view.update(shop, if (autoplayer != null) shop.ringAt else ring, shop.pressed, palms, dt)
        viewNanos += java.lang.System.nanoTime() - t2
        if (panelsDirty) placePanels()
        if (toastTimer > 0f) {
            toastTimer -= dt
            if (toastTimer <= 0f) nextToast()
        }
        saveTimer -= dt
        if (saveTimer <= 0f) save()
        logTimer -= dt
        if (logTimer <= 0f) {
            logTimer = 15f
            Log.i(TAG, "head=$headScene table-head=$headTable ${debugState()}")
        }
        publishTimer -= dt
        if (publishTimer <= 0f) publish()
        busyNanos += java.lang.System.nanoTime() - start
    }

    private fun steadyHead(dt: Float): Vec3 {
        val d = headTable - viewHead
        val far = d.length()
        if (far > HEAD_SETTLE) viewHeadMoving = true
        if (viewHeadMoving) {
            viewHead = viewHead + d * (dt * HEAD_FOLLOW_RATE).coerceAtMost(1f)
            if (far < HEAD_SETTLE / 4f) viewHeadMoving = false
        }
        return viewHead
    }

    /** The ring shows while the pointer is on the table, and for a moment after it leaves. */
    private fun currentRing(): Vec3? {
        if (shop.pressed) {
            if (!debugHold && time - pointerSeen > STUCK_PRESS) shop.pressed = false
            return ringAt
        }
        return ringAt?.takeIf { time - pointerSeen < RING_LINGER }
    }

    private fun readHead(dt: Float) {
        val pose = runCatching { hmd.latestData?.hmdPose }.getOrNull()
        if (pose == null) {
            waitedForHead += dt
            if (!placed && waitedForHead > HEAD_TIMEOUT) place(Vec3(0f, DEFAULT_EYE, 0f), 0f)
            return
        }
        val position = root.convertPositionFrom(pose.position, null)
        headScene = Vec3(position.x, position.y, position.z)
        val f = root.convertRotationFrom(pose.rotation, null).rotateVector(Vector3(0f, 0f, -1f))
        // Looking nearly straight up or down says nothing about which way the player faces.
        gaze = if (sqrt(f.x * f.x + f.z * f.z) > 0.3f) atan2(-f.x, -f.z) else null
        if (!placed) {
            place(headScene, gaze ?: 0f)
            openMenu()
        }
        headTable = toTable(headScene)
        if (screen != Screen.PLAY) followGaze(dt)
    }

    /** The menu starts out straight ahead of the table, from where the player is now. */
    private fun openMenu() {
        menuYaw = tableYaw
        menuFrom = headScene
        menuFollowing = false
        lookedAway = 0f
        panelsDirty = true
    }

    /**
     * The menu stays put while the player glances around, and swings round to them once they have
     * looked well away for a moment, so it is always where they mean "ahead" to be.
     */
    private fun followGaze(dt: Float) {
        val g = gaze ?: return
        val off = Math.IEEEremainder((g - menuYaw).toDouble(), 2.0 * PI).toFloat()
        if (!menuFollowing) {
            lookedAway = if (kotlin.math.abs(off) > MENU_FOLLOW_ANGLE) lookedAway + dt else 0f
            if (lookedAway > MENU_FOLLOW_DELAY) menuFollowing = true
        }
        if (menuFollowing) {
            menuYaw += off * (dt * MENU_FOLLOW_RATE).coerceAtMost(1f)
            menuFrom = headScene
            panelsDirty = true
            if (kotlin.math.abs(off) < 0.05f) {
                menuFollowing = false
                lookedAway = 0f
            }
        }
    }

    /**
     * Stands the table in front of [head], facing it along [yaw]: the far edge is a comfortable
     * reach away and the top sits a forearm below the eyes, whether the player sits or stands.
     */
    private fun place(head: Vec3, yaw: Float) {
        placed = true
        naturalTop = head.y - EYE_ABOVE_TABLE
        tableYaw = yaw
        stand(head.x - sin(yaw) * TABLE_DISTANCE, head.z - cos(yaw) * TABLE_DISTANCE, head.y)
        Log.i(TAG, "table placed at $tableOrigin yaw ${yaw * RAD_TO_DEG} for head $head")
    }

    /** Stands the table at ([x], [z]) at its natural height plus the player's raise. */
    private fun stand(x: Float, z: Float, eye: Float) {
        val top = (naturalTop + shop.ledger.tableRaise / 100f).coerceIn(MIN_TABLE, MAX_TABLE)
        tableOrigin = Vec3(x, top, z)
        eyeOverTable = eye - top
        panelsDirty = true
        table.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(x, top, z))
            setEulerAngles(EulerAngles(0f, tableYaw * RAD_TO_DEG, 0f))
        }
        room.fit(top)
    }

    /**
     * Seats the player at the table again, facing the way the menu stands. The menu only turns
     * when the player has turned, so pressing while glancing elsewhere never swings the table.
     */
    private fun reseat() {
        place(headScene, menuYaw)
    }

    private fun checkPermissions(dt: Float) {
        permissionTimer -= dt
        if (permissionTimer > 0f || handsStarted) return
        permissionTimer = 1f
        if (ContextCompat.checkSelfPermission(context, HAND_TRACKING_PERMISSION) != PackageManager.PERMISSION_GRANTED) return
        handsStarted = true
        runCatching { hands.start() }
            .onSuccess { Log.i(TAG, "hand tracking ${hands.supportState}") }
            .onFailure { Log.w(TAG, "hand tracking unavailable", it) }
    }

    /** A bare hand skimming the tabletop flips what it brushes, like the ring does. */
    private fun readHands(dt: Float) {
        palms.clear()
        palms.addAll(debugPalms)
        debugPalms.clear()
        if (!handsStarted || dt <= 0f) return
        val data = runCatching { hands.latestData }.getOrNull() ?: return
        sweep(0, data.left, dt)
        sweep(1, data.right, dt)
    }

    private fun sweep(side: Int, pose: HandPose?, dt: Float) {
        val palm = pose?.handJoints?.firstOrNull { it.index.name == "PALM" }
        if (palm == null) {
            lastPalm.remove(side)
            return
        }
        val p = root.convertPositionFrom(palm.position, null).let { toTable(Vec3(it.x, it.y, it.z)) }
        val before = lastPalm.put(side, p) ?: return
        val speed = distanceXZ(p, before) / dt
        if (p.y in -0.03f..Table.TOUCH_HEIGHT && Table.contains(p.x, p.z) && speed > SWEEP_SPEED) palms += p.withY(0f)
    }

    // ---------------------------------------------------------------- feedback

    private fun react() {
        for (e in shop.events) {
            when (e) {
                is Event.Flipped -> if (e.bottle.source == Source.HAND) sfx.play(Sound.FLICK, pitch = 0.9f + random.nextFloat() * 0.3f)
                is Event.Landed -> landed(e)
                is Event.Spawned -> if (!e.bottle.golden) sfx.play(Sound.DROP)
                is Event.Payoff ->
                    if (e.earned > 0.0) {
                        sfx.play(Sound.COIN, pitch = 1.1f)
                        view.jackpot(e.earned)
                    }
                is Event.Cast -> {
                    sfx.play(castSound(e.ability))
                    view.ability(e.ability)
                }
                is Event.Ended -> Unit
                is Event.BotFlick -> sfx.play(Sound.BOT, pitch = 0.9f + random.nextFloat() * 0.4f)
                is Event.Unlocked -> {
                    say("成就解锁 · ${e.achievement.zh}：${e.achievement.desc}")
                    sfx.play(Sound.ACHIEVEMENT)
                }
                is Event.WentPublic -> {
                    say("敲钟上市！获得 ${e.shares} 股，所有收益永久 +${(e.shares * 5)}%")
                    sfx.play(Sound.IPO)
                    view.celebrate()
                    save()
                }
                Event.Slam -> sfx.play(Sound.SLAM)
                is Event.Knocked -> {
                    sfx.play(Sound.KNOCK, pitch = 0.85f + 0.08f * e.chain.coerceAtMost(8) + random.nextFloat() * 0.1f)
                    view.knocked(Vec3(e.bottle.x, 0.03f, e.bottle.z), e.chain)
                }
                is Event.Fizzed -> {
                    sfx.play(Sound.FIZZ, pitch = 0.9f + random.nextFloat() * 0.3f)
                    view.fizz(Vec3(e.bottle.x, BottleSize.HEIGHT * 0.6f, e.bottle.z))
                }
                is Event.Rolled -> sfx.play(Sound.BOWL, volume = 0.45f, pitch = 1.7f)
                is Event.Gushed -> {
                    sfx.play(Sound.GUSH)
                    view.gush(e.at, Workshop.GUSH_RADIUS)
                }
                is Event.Corked -> {
                    sfx.play(Sound.CORK)
                    view.cork(e.from, Vec3(e.target.x, BottleSize.HEIGHT, e.target.z), e.seconds)
                }
                is Event.Entangled -> {
                    sfx.play(Sound.ENTANGLE)
                    view.entangle(Vec3(e.source.x, 0.1f, e.source.z), Vec3(e.other.x, 0.1f, e.other.z))
                }
                is Event.Strike -> {
                    sfx.play(Sound.STRIKE, pitch = 0.9f + 0.03f * e.count.coerceAtMost(10))
                    view.shock(e.at, 0.25f)
                    view.sparkle(e.at, 10, TableView.WHITE)
                }
            }
        }
        shop.events.clear()
    }

    private fun landed(e: Event.Landed) {
        val b = e.bottle
        val at = Vec3(b.x, e.pose.centerY, b.z)
        when (e.pose) {
            Pose.UPRIGHT -> sfx.play(Sound.CLINK, pitch = 1.3f - b.tier.ordinal * 0.08f + random.nextFloat() * 0.06f)
            Pose.HEADSTAND -> sfx.play(Sound.HEADSTAND)
            Pose.SIDE -> {
                sfx.play(Sound.THUNK, pitch = 0.9f + random.nextFloat() * 0.3f)
                view.dustPuff(at)
            }
        }
        val big = e.pose == Pose.HEADSTAND || b.double || e.luckyGold || b.bonus >= 3.0
        view.payout(at, e.payout, big)
        when {
            e.luckyGold -> {
                sfx.play(Sound.GOLDEN)
                view.sparkle(at, 24)
            }
            e.pose == Pose.HEADSTAND -> view.sparkle(at, 14, TableView.PINK)
            b.double && e.payout > 0.0 -> view.sparkle(at, 10, TableView.WHITE)
        }
        if (e.caps > 0.0) {
            view.capsGained(at, e.caps)
            sfx.play(Sound.CAP_POP)
        }
        if (e.combo > 0 && e.combo % 10 == 0) sfx.play(Sound.COMBO, pitch = (0.9f + e.combo / 100f).coerceAtMost(1.8f))
    }

    private fun castSound(a: Ability) =
        when (a) {
            Ability.SLAM -> Sound.CLICK
            Ability.BOWLING -> Sound.BOWL
            Ability.WHIRL -> Sound.WHIRL
            Ability.RAIN -> Sound.RAIN
            Ability.CHAIN -> Sound.CHAIN
            Ability.ROCKET -> Sound.ROCKET
        }

    private fun say(text: String) {
        if (toast == null) {
            toast = text
            toastTimer = TOAST_SECONDS
            publishTimer = 0f
        } else if (toasts.size < 6) {
            toasts.addLast(text)
        }
    }

    private fun nextToast() {
        toast = toasts.removeFirstOrNull()
        toastTimer = if (toast != null) TOAST_SECONDS else 0f
        publishTimer = 0f
    }

    // ---------------------------------------------------------------- panels

    /*
     * Table and scene-root conversions are done here rather than with Entity.convertPositionTo,
     * which logs an error for every call between an entity and its ancestor.
     */

    /** A table-space point in the scene root's space. */
    private fun toScene(local: Vec3): Vec3 {
        val c = cos(tableYaw)
        val s = sin(tableYaw)
        return Vec3(tableOrigin.x + local.x * c + local.z * s, tableOrigin.y + local.y, tableOrigin.z - local.x * s + local.z * c)
    }

    /** A point in the scene root's space, in table space. */
    fun toTable(scene: Vec3): Vec3 {
        val c = cos(tableYaw)
        val s = sin(tableYaw)
        val dx = scene.x - tableOrigin.x
        val dz = scene.z - tableOrigin.z
        return Vec3(dx * c - dz * s, scene.y - tableOrigin.y, dx * s + dz * c)
    }

    /**
     * Shows the current screen's panels and turns them toward a fixed point: the seat the table was
     * placed for, or where the menu was opened from. Aiming at the live head would swing them with
     * every small movement, a frame behind the display, which reads as the panels shaking.
     */
    private fun placePanels() {
        val playing = screen == Screen.PLAY
        show(hud, playing)
        show(shopPanel, playing)
        show(powersPanel, playing)
        show(menuPanel, !playing)
        if (playing) {
            val seat = toScene(Vec3(0f, eyeOverTable, TABLE_DISTANCE))
            hang(hud, HUD_AT, HUD_SCALE, seat)
            hang(shopPanel, Vec3(-SIDE_AT.x, SIDE_AT.y, SIDE_AT.z), SIDE_SCALE, seat)
            hang(powersPanel, SIDE_AT, SIDE_SCALE, seat)
        } else {
            val at = menuFrom + Vec3(-sin(menuYaw) * MENU_DISTANCE, MENU_DROP, -cos(menuYaw) * MENU_DISTANCE)
            hangAt(menuPanel, at, MENU_SCALE, menuFrom)
        }
        // The panel entities arrive from the stage a little after the session starts.
        panelsDirty = hud == null || shopPanel == null || powersPanel == null || menuPanel == null
    }

    private fun show(panel: Entity?, visible: Boolean) {
        if (panel != null && panel.selfEnabled != visible) panel.enabled = visible
    }

    private fun hang(panel: Entity?, local: Vec3, scale: Float, eye: Vec3) = hangAt(panel, toScene(local), scale, eye)

    private fun hangAt(panel: Entity?, p: Vec3, scale: Float, eye: Vec3) {
        val e = panel ?: return
        val dx = eye.x - p.x
        val dy = eye.y - p.y
        val dz = eye.z - p.z
        val yaw = atan2(dx, dz)
        val pitch = atan2(-dy, sqrt(dx * dx + dz * dz))
        e.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(p.x, p.y, p.z))
            setEulerAngles(EulerAngles(pitch * RAD_TO_DEG, yaw * RAD_TO_DEG, 0f))
            setScaleVector(Vector3(scale, scale, scale))
        }
    }

    private fun publish() {
        publishTimer = PUBLISH_INTERVAL
        val model = UiModel.of(shop, toast, screen, settingsFrom, offline, published)
        if (model == published) return
        published = model
        main.post { ui.value = model }
    }

    private fun save() {
        saveTimer = SAVE_INTERVAL
        shop.ledger.savedAt = java.lang.System.currentTimeMillis()
        store.save(shop.ledger)
    }

    private fun applySettings() {
        sfx.enabled = shop.ledger.sound
        music.setPlaying(shop.ledger.music)
    }

    // ---------------------------------------------------------------- pointer and debug input

    /**
     * The pointer ray on the tabletop, in table space, from the UI thread. [at] is null when the
     * ray is somewhere else.
     */
    fun pointer(at: Vec3?, down: Boolean, up: Boolean) = post {
        val onTable = at?.takeIf { screen == Screen.PLAY }?.let { ontoTable(it) }
        if (onTable != null) {
            ringAt = Vec3(Table.clampX(onTable.x), 0f, Table.clampZ(onTable.z))
            pointerSeen = time
        } else if (shop.pressed) {
            pointerSeen = time
        }
        if (down && onTable != null) {
            shop.pressed = true
            releaseAfterFrame = false
        }
        if (up) releaseAfterFrame = true
    }

    /**
     * While pressed, the platform reports the pointer on a plane facing the viewer through the
     * press point rather than on the surface it pressed, so the point is followed along the gaze
     * down to the tabletop. Null when it is level with or above the eyes.
     */
    private fun ontoTable(at: Vec3): Vec3? {
        if (kotlin.math.abs(at.y) < 0.002f) return at
        val h = headTable
        val drop = h.y - at.y
        if (drop < 0.02f) return null
        return h + (at - h) * (h.y / drop)
    }

    internal fun press(x: Float, z: Float, hold: Boolean) {
        ringAt = Vec3(Table.clampX(x), 0f, Table.clampZ(z))
        pointerSeen = time
        shop.pressed = true
        releaseAfterFrame = !hold
        debugHold = hold
    }

    internal fun release() {
        releaseAfterFrame = true
        debugHold = false
    }

    /** A hand sweep over (x, z) during the next frame, as hand tracking would report it. */
    internal fun sweepAt(x: Float, z: Float) {
        debugPalms += Vec3(x, 0f, z)
    }

    internal fun reset() {
        store.clear()
        shop = Workshop(shop.ledger.startedOver())
        offline = 0.0
        view.clear()
        applySettings()
        publishTimer = 0f
    }

    internal fun lighting(intensity: Float, ambient: Float, pitch: Float, yaw: Float) {
        room.setSun(intensity)
        gpu.ambient = ambient
        room.aimSun(pitch, yaw)
    }

    fun post(command: () -> Unit) {
        commands += command
    }

    fun debugCommand(line: String) = post { DebugBridge.run(this, line) }

    internal fun debugState(): String {
        val l = shop.ledger
        val fps = frames / frameSeconds.coerceAtLeast(0.001f)
        val n = frames.coerceAtLeast(1)
        // busy is all of this session's work in a frame; long frames with little busy time were
        // spent elsewhere on the thread, in the panels or the platform.
        val perFrame =
            "sim=${"%.1f".format(simNanos / 1e6 / n)}ms view=${"%.1f".format(viewNanos / 1e6 / n)}ms busy=${"%.1f".format(busyNanos / 1e6 / n)}ms " +
                "long=$longFrames worst=${(worstFrame * 1000).toInt()}ms calls=${"%.1f".format(RendererCalls.take() / n.toFloat())}"
        simNanos = 0L
        viewNanos = 0L
        busyNanos = 0L
        longFrames = 0
        worstFrame = 0f
        frames = 0
        frameSeconds = 0f
        return "screen=$screen game=${"%.1f".format(shop.time / 60.0)}m fps=${"%.0f".format(fps)} $perFrame money=${Num.short(l.money)} caps=${Num.short(l.caps)} rate=${Num.short(shop.incomeRate)}/s bottles=${shop.bottles.size} " +
            "owned=${l.owned.joinToString(",")} bots=${l.bots} recycler=${l.recycler} skills=${l.skillLevels} flips=${l.flips} ups=${l.uprights} " +
            "first=${shop.bottles.take(3).joinToString { "(%.2f,%.2f)".format(it.x, it.z) }} combo=${shop.combo} charges=${l.charges.joinToString(",")} shares=${l.shares} pressed=${shop.pressed} ring=$ringAt auto=${auto != null} x$timeScale"
    }

    // ---------------------------------------------------------------- GameActions

    private fun buy(done: Boolean) {
        if (done) {
            sfx.play(Sound.BUY)
            publishTimer = 0f
        } else {
            sfx.play(Sound.DENY)
        }
    }

    override fun buyTier(tier: Tier) = post { buy(shop.buyTier(tier)) }

    override fun buyBot() = post { buy(shop.buyBot()) }

    override fun buyRecycler() = post {
        val done = shop.buyRecycler()
        buy(done)
        if (done) {
            say("瓶盖回收机就位：立住的瓶子会掉瓶盖，去「技能」页花掉它们")
            view.sparkle(Vec3(RoomView.RECYCLER_X, RoomView.RECYCLER_TOP + 0.1f, RoomView.RECYCLER_Z), 30)
        }
    }

    override fun buyUpgrade(upgrade: Upgrade) = post { buy(shop.buyUpgrade(upgrade)) }

    override fun buySkill(skill: Skill) = post { buy(shop.buySkill(skill)) }

    override fun unlockAbility(ability: Ability) = post {
        val done = shop.unlockAbility(ability)
        buy(done)
        if (done) say("解锁能力 · ${ability.zh}：${ability.desc}")
    }

    override fun cast(ability: Ability) = post { if (!shop.cast(ability)) sfx.play(Sound.DENY) }

    override fun refill(ability: Ability) = post { buy(shop.refill(ability)) }

    override fun goPublic() = post { if (!shop.goPublic()) sfx.play(Sound.DENY) }

    override fun setAutoCast(on: Boolean) = post {
        shop.ledger.autoCast = on
        sfx.play(Sound.CLICK)
        publishTimer = 0f
    }

    override fun setMusic(on: Boolean) = post {
        shop.ledger.music = on
        applySettings()
        publishTimer = 0f
    }

    override fun setSound(on: Boolean) = post {
        shop.ledger.sound = on
        applySettings()
        sfx.play(Sound.CLICK)
        publishTimer = 0f
    }

    override fun recenter() = post {
        reseat()
        sfx.play(Sound.CLICK)
    }

    override fun raiseTable(cm: Int) = post {
        val l = shop.ledger
        val raise = (l.tableRaise + cm).coerceIn(-MAX_RAISE_CM, MAX_RAISE_CM)
        if (raise == l.tableRaise) {
            sfx.play(Sound.DENY)
            return@post
        }
        l.tableRaise = raise
        stand(tableOrigin.x, tableOrigin.z, tableOrigin.y + eyeOverTable)
        sfx.play(Sound.CLICK)
        publishTimer = 0f
    }

    override fun start() = post {
        reseat()
        screen = Screen.PLAY
        sfx.play(Sound.PAGE)
        if (offline > 0.0) say("欢迎回来！离线期间帮手们赚了 ${Num.money(offline)}")
        offline = 0.0
        publishTimer = 0f
    }

    override fun newGame() = post {
        reset()
        reseat()
        screen = Screen.PLAY
        sfx.play(Sound.PAGE)
    }

    override fun show(screen: Screen) = post {
        if (screen == this.screen) return@post
        if (screen == Screen.TITLE) save()
        if (screen == Screen.SETTINGS) settingsFrom = this.screen
        if (this.screen == Screen.PLAY) openMenu()
        this.screen = screen
        shop.pressed = false
        ringAt = null
        sfx.play(Sound.PAGE)
        publishTimer = 0f
    }

    override fun close() {
        save()
        runCatching { hmd.stop() }
        runCatching { if (handsStarted) hands.stop() }
        music.close()
        sfx.close()
        gpu.close()
    }

    companion object {
        const val TAG = "Flipworks"
        const val HAND_TRACKING_PERMISSION = "com.picovr.permission.HAND_TRACKING"
        private const val MAX_STEP = 0.05f
        private const val DEFAULT_EYE = 1.6f

        /** The tabletop sits this far below the eyes and its middle this far ahead of them. */
        private const val EYE_ABOVE_TABLE = 0.62f
        private const val TABLE_DISTANCE = 0.8f
        private const val MIN_TABLE = 0.45f
        private const val MAX_TABLE = 1.25f
        private const val HEAD_TIMEOUT = 1.5f

        /** The menu turns to follow the player after they look this far away (radians) for this long. */
        private const val MENU_FOLLOW_ANGLE = 0.45f
        private const val MENU_FOLLOW_DELAY = 1f
        private const val MENU_FOLLOW_RATE = 4f
        private const val MENU_DISTANCE = 0.85f
        private const val MENU_DROP = -0.14f
        const val MAX_RAISE_CM = 30

        /** A hand must skim the table at least this fast (m/s) to flip; a resting hand does nothing. */
        private const val SWEEP_SPEED = 0.3f
        private const val RING_LINGER = 0.6f

        /** A press with no pointer news for this long lost its release event. */
        private const val STUCK_PRESS = 2.5f
        private const val TOAST_SECONDS = 3.5f
        private const val PUBLISH_INTERVAL = 0.2f

        /** A frame this long missed at least one refresh of the headset's 90 Hz display. */
        private const val LONG_FRAME = 1.5f / 90f

        /** How far the head must move before billboards turn to follow it, and how fast they then do. */
        private const val HEAD_SETTLE = 0.12f
        private const val HEAD_FOLLOW_RATE = 4f
        private const val SAVE_INTERVAL = 10f

        /** Fill light on every lit surface, standing in for environment lighting a Full Space stage lacks. */
        private const val AMBIENT = 0.35f
        /*
         * Panel centers in table space. All three stand behind the far edge with their lower edges
         * above the tabletop, so from the player's eyes they can only cover the wall behind the
         * table, never the table or a bottle in flight over it, at any table height.
         */
        private val HUD_AT = Vec3(0f, 0.3f, -0.5f)
        private val SIDE_AT = Vec3(0.88f, 0.42f, -0.58f)

        /*
         * A panel dp measures about 0.6 mm in a Full Space stage (measured on the emulator), too
         * small to read at table distance, so the panels are scaled up.
         */
        private const val HUD_SCALE = 1.7f
        private const val SIDE_SCALE = 1.8f
        private const val MENU_SCALE = 1.3f
        private const val RAD_TO_DEG = (180.0 / PI).toFloat()
    }
}
