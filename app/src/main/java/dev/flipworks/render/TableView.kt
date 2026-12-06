package dev.flipworks.render

import com.pico.spatial.core.ecs.Entity
import dev.flipworks.sim.Ability
import dev.flipworks.sim.Bot
import dev.flipworks.sim.Bottle
import dev.flipworks.sim.BottleSize
import dev.flipworks.sim.Num
import dev.flipworks.sim.Pose
import dev.flipworks.sim.Rules
import dev.flipworks.sim.Rules.palmRadius
import dev.flipworks.sim.Rules.ringRadius
import dev.flipworks.sim.Tier
import dev.flipworks.sim.Vec3
import dev.flipworks.sim.Workshop
import dev.flipworks.sim.Workshop.Companion.EPHEMERAL_FADE
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Everything on and above the table that moves: bottles, their shadows, helper bots, the ring,
 * flying caps, floating payouts and particles. All positions are in table space.
 *
 * The solid figures share one skinned [Rig] and the effects one [Quads] mesh, so a frame costs
 * two renderer calls however busy the table is.
 */
class TableView(private val assets: Assets, table: Entity) {
    private val solids = Rig("solids", table, assets.gpu)
    private val effects = Quads("effects", table, assets.gpu)

    // A tier never has more than its maximum on the table, plus one standing on the shelf.
    private val bottles = Tier.entries.map { solids.kind(assets.bottleMesh[it.ordinal], assets.bottleMaterial[it.ordinal], it.max + 1) }
    // Golden bottles rain in the best tier owned, so only that tier keeps room for them.
    private val golden = Tier.entries.map { solids.kind(assets.bottleMesh[it.ordinal], assets.goldenMaterial[it.ordinal], 0) }
    private val botKind = solids.kind(assets.bot, assets.botMaterial, Rules.BOT_LIMIT)
    private val ballKind = solids.kind(assets.ball, assets.ballMaterial, 1)
    private val caps = solids.kind(assets.cap, assets.capMaterial, MAX_FLIGHTS)
    // A champagne pops at most one cork per landing, and a cork lands before its bottle flips again.
    private val corkKind = solids.kind(assets.cork, assets.corkMaterial, Tier.CHAMPAGNE.max)

    // Effects draw in the order they are made: what lies on the table first, light added last.
    // Each holds about as many as a busy table shows at once, so the mesh is rarely built again;
    // an unused quad costs a few bytes of the frame's upload and nothing else.
    private val shadows = effects.kind(assets.shadow, flat = true, capacity = Tier.entries.sumOf { it.max } + GOLDEN_ROOM + Rules.BOT_LIMIT + 1)
    private val ringIdle = effects.kind(assets.ringIdle, flat = true, capacity = 1)
    private val ringPressed = effects.kind(assets.ringPressed, flat = true, capacity = 1)
    private val palmRings = effects.kind(assets.ringPalm, flat = true, capacity = 2)
    private val shocks = effects.kind(assets.shockwave, flat = true, capacity = 16)
    private val whirl = effects.kind(assets.whirl, flat = true, capacity = 6)
    private val dust = effects.kind(assets.dust, flat = false, capacity = MAX_PARTICLES)
    private val glyphs = listOf(assets.glyphMoney, assets.glyphCaps, assets.glyphBig).map { effects.kind(it, flat = false, capacity = GLYPH_ROOM) }
    private val flame = effects.kind(assets.flame, flat = false, capacity = MAX_PARTICLES)
    private val gold = effects.kind(assets.sparkleGold, flat = false, capacity = MAX_PARTICLES)
    private val white = effects.kind(assets.sparkleWhite, flat = false, capacity = MAX_PARTICLES)
    private val pink = effects.kind(assets.sparklePink, flat = false, capacity = 96)

    /** By particle kind: [GOLD], [WHITE], [PINK], [FLAME], [DUST]. */
    private val particleKinds = listOf(gold, white, pink, flame, dust)

    private val particles = Array(MAX_PARTICLES) { Particle() }
    private var particleCount = 0
    private val popups = ArrayList<Popup>()
    private val flights = ArrayList<CapFlight>()
    private val corks = ArrayList<CapFlight>()
    private val shockwaves = ArrayList<Shock>()
    private val random = Random(11)

    /** Where the player's eyes are, in table space; billboards face it. */
    var head = Vec3(0f, 0.62f, 0.8f)

    /** Table height above the floor, to stand the collection on the wall shelf. */
    var tableHeight = 1f

    private class Particle {
        var kind = 0
        var x = 0f
        var y = 0f
        var z = 0f
        var vx = 0f
        var vy = 0f
        var vz = 0f
        var age = 0f
        var life = 1f
        var size = 0.02f
        var gravity = 0f
    }

    private class Popup(val text: String, val style: Int, var pos: Vec3, val size: Float, val life: Float) {
        var age = 0f
        var scale = 0.6f
    }

    private class CapFlight(val from: Vec3, val to: Vec3, val duration: Float) {
        var t = 0f
    }

    private class Shock(val at: Vec3, val radius: Float, val life: Float) {
        var age = 0f
    }

    /** Drops every effect in flight, for a fresh run. */
    fun clear() {
        particleCount = 0
        popups.clear()
        flights.clear()
        corks.clear()
        shockwaves.clear()
    }

    // ---------------------------------------------------------------- per frame

    fun update(shop: Workshop, ring: Vec3?, pressed: Boolean, palms: List<Vec3>, dt: Float) {
        val t = shop.time.toFloat()
        shadows.begin()
        drawBottles(shop)
        drawBots(shop.bots, t)
        drawBall(shop.ball)
        shadows.end()
        drawRing(shop, ring, pressed, palms)
        drawWhirl(shop.whirlAt, t)
        rocketFlames(shop)
        stepFlights(dt)
        stepCorks(dt)
        stepShocks(dt)
        stepParticles(dt)
        stepPopups(dt)
        solids.send()
        effects.send()
    }

    private fun drawBottles(shop: Workshop) {
        Tier.entries.lastOrNull { shop.ledger.owned(it) > 0 }?.let { golden[it.ordinal].reserve(GOLDEN_ROOM) }
        for (b in bottles) b.begin()
        for (b in golden) b.begin()
        for (b in shop.bottles) {
            val c = b.center()
            val tilt = b.tilt()
            val yaw = b.heading()
            val scale = if (b.ephemeral && b.fade > 0f) (b.fade / EPHEMERAL_FADE).coerceIn(0f, 1f) else 1f
            val kind = if (b.golden) golden[b.tier.ordinal] else bottles[b.tier.ordinal]
            kind.put(c.x, c.y, c.z, Rotation.yawTiltSpin(yaw, tilt, b.spin()), scale)
            shadow(c, b, scale)
        }
        // One of each tier owned stands on the wall shelf as a collection.
        for (tier in Tier.entries) {
            if (shop.ledger.owned(tier) == 0) continue
            val i = tier.ordinal
            val y = (if (i < 4) RoomView.SHELF_LOW else RoomView.SHELF_HIGH) - tableHeight + BottleSize.HEIGHT * SHELF_SCALE / 2f
            val x = ((i % 4) - 1.5f) * 0.42f
            bottles[i].put(x, y, RoomView.SHELF_Z, Rotation.yaw(0.5f), SHELF_SCALE)
        }
        for (b in bottles) b.end()
        for (b in golden) b.end()
    }

    private fun shadow(c: Vec3, b: Bottle, scale: Float) {
        val lift = (c.y - b.outcome.centerY).coerceAtLeast(0f)
        val fade = (1f - lift * 1.6f).coerceIn(0.25f, 1f) * scale
        val lying = b.motion == null && b.pose == Pose.SIDE
        val w = BottleSize.RADIUS * 3.2f * fade
        val d = (if (lying) BottleSize.HEIGHT * 1.25f else BottleSize.RADIUS * 3.2f) * fade
        shadows.put(c.x, SHADOW_Y, c.z, Rotation.yaw(b.heading()), w, 1f, d)
    }

    private fun drawBots(bots: List<Bot>, t: Float) {
        botKind.begin()
        for (bot in bots) {
            val dip = if (bot.dive >= 0f) sin(bot.dive * PI.toFloat()) * DIVE_DEPTH else 0f
            val bob = sin(t * 1.7f + bot.id * 1.7f) * 0.006f
            val x = bot.pos.x
            val y = bot.pos.y - dip + bob
            val z = bot.pos.z
            val fx = head.x - x
            val fz = head.z - z
            val len = sqrt(fx * fx + fz * fz).coerceAtLeast(1e-4f)
            val nx = fx / len
            val nz = fz / len
            val yaw = atan2(nx, nz)
            botKind.put(x, y, z, Rotation.yaw(yaw))
            val lift = y.coerceAtLeast(0f)
            val s = (0.09f - lift * 0.12f).coerceAtLeast(0.03f)
            shadows.put(x, SHADOW_Y, z, Rotation.NONE, s, 1f, s)
        }
        botKind.end()
    }

    private fun drawBall(at: Vec3?) {
        ballKind.fill {
            if (at == null) return@fill
            // Rolling without slipping along +X turns it about -Z by distance over radius.
            put(at.x, at.y, at.z, Rotation.roll(-at.x / Workshop.BALL_RADIUS))
        }
        if (at != null) {
            val s = Workshop.BALL_RADIUS * 3f
            shadows.put(at.x, SHADOW_Y, at.z, Rotation.NONE, s, 1f, s)
            if (random.nextFloat() < 0.5f) emit(DUST, Vec3(at.x - Workshop.BALL_RADIUS, 0.01f, at.z), Vec3(-0.2f, 0.12f, (random.nextFloat() - 0.5f) * 0.3f), 0.5f, 0.03f)
        }
    }

    private fun drawRing(shop: Workshop, ring: Vec3?, pressed: Boolean, palms: List<Vec3>) {
        ringIdle.begin()
        ringPressed.begin()
        if (ring != null) {
            val d = shop.ledger.ringRadius() * 2f * RING_DECAL
            (if (pressed) ringPressed else ringIdle).put(ring.x, RING_Y, ring.z, Rotation.NONE, d, 1f, d)
        }
        ringIdle.end()
        ringPressed.end()
        palmRings.fill {
            for (p in palms) {
                val d = shop.ledger.palmRadius() * 2f * RING_DECAL
                put(p.x, RING_Y, p.z, Rotation.NONE, d, 1f, d)
            }
        }
    }

    private fun drawWhirl(at: Vec3?, t: Float) {
        whirl.fill {
            if (at == null) return@fill
            for (k in 0 until 6) {
                val h = 0.02f + k * 0.05f
                val r = 0.05f + k * 0.022f + sin(t * 6f + k) * 0.006f
                val sway = sin(t * 3f + k * 0.7f) * 0.02f * k
                put(at.x + sway, h, at.z, Rotation.yaw(t * (8f + k)), r * 2f, 1f, r * 2f)
            }
        }
        if (at != null && random.nextFloat() < 0.6f) {
            val a = random.nextFloat() * TWO_PI
            emit(DUST, Vec3(at.x + cos(a) * 0.12f, 0.02f, at.z + sin(a) * 0.12f), Vec3(-sin(a) * 0.4f, 0.5f, cos(a) * 0.4f), 0.7f, 0.035f)
        }
    }

    private fun rocketFlames(shop: Workshop) {
        for (b in shop.bottles) {
            if (!b.rocket || !b.airborne) continue
            if (random.nextFloat() > 0.7f) continue
            val c = b.center()
            val tilt = b.tilt()
            val yaw = b.heading()
            val ux = sin(yaw) * sin(tilt)
            val uy = cos(tilt)
            val uz = cos(yaw) * sin(tilt)
            val half = BottleSize.HEIGHT / 2f
            emit(FLAME, Vec3(c.x - ux * half, c.y - uy * half, c.z - uz * half), Vec3(-ux * 0.5f, -uy * 0.5f - 0.2f, -uz * 0.5f), 0.35f, 0.04f)
        }
    }

    // ---------------------------------------------------------------- effects from events

    /** Floating payout over a landing; headstands, doubles and gold ones are bigger. */
    fun payout(at: Vec3, amount: Double, big: Boolean) {
        if (amount <= 0.0) return
        // With dozens of bots landing bottles the payouts would bury each other, so only a few show at once.
        if (crowded(if (big) BIG else MONEY, if (big) MAX_BIG_POPUPS else MAX_SMALL_POPUPS)) return
        popup("+$" + Num.short(amount), if (big) BIG else MONEY, at + Vec3(0f, 0.1f, 0f), if (big) 0.055f else 0.035f)
    }

    /** What an ability's cast earned, large over the middle of the table once its last bottle lands. */
    fun jackpot(amount: Double) {
        popup("+$" + Num.short(amount), BIG, Vec3(0f, 0.3f, -0.1f), 0.075f, life = 2.4f)
    }

    fun capsGained(from: Vec3, amount: Double) {
        if (amount <= 0.0) return
        val to = Vec3(RoomView.RECYCLER_X, RoomView.RECYCLER_TOP + 0.08f, RoomView.RECYCLER_Z)
        if (flights.size < MAX_FLIGHTS) flights += CapFlight(from + Vec3(0f, 0.08f, 0f), to, 0.7f + random.nextFloat() * 0.3f)
        if (!crowded(CAPS, MAX_CAP_POPUPS)) popup("+" + Textures.CAP_GLYPH + Num.short(amount), CAPS, from + Vec3(0f, 0.16f, 0f), 0.03f)
    }

    private fun crowded(style: Int, limit: Int) = popups.count { it.style == style } >= limit

    fun sparkle(at: Vec3, count: Int, kind: Int = GOLD, spread: Float = 0.08f, speed: Float = 0.6f) {
        // A busy table gets thinner bursts, so a big one still has room.
        val n = (count * (1f - particleCount.toFloat() / MAX_PARTICLES)).toInt().coerceAtLeast(1)
        repeat(n) {
            val dir = Vec3(random.nextFloat() * 2f - 1f, random.nextFloat() * 1.2f, random.nextFloat() * 2f - 1f).normalized()
            emit(kind, at + dir * (spread * random.nextFloat()), dir * (speed * (0.4f + random.nextFloat())), 0.6f + random.nextFloat() * 0.5f, 0.025f + random.nextFloat() * 0.02f, gravity = 0.6f)
        }
    }

    fun dustPuff(at: Vec3) {
        repeat(if (particleCount > MAX_PARTICLES / 2) 2 else 4) {
            val a = random.nextFloat() * TWO_PI
            emit(DUST, Vec3(at.x, 0.01f, at.z), Vec3(cos(a) * 0.15f, 0.08f, sin(a) * 0.15f), 0.45f, 0.025f)
        }
    }

    /** A neighbour knocked over: a puff where it was hit, and the chain length once it runs. */
    fun knocked(at: Vec3, chain: Int) {
        dustPuff(at)
        if (chain >= 2 && !crowded(BIG, MAX_BIG_POPUPS)) popup("×$chain", BIG, at + Vec3(0f, 0.14f, 0f), 0.03f + 0.004f * chain.coerceAtMost(6))
    }

    /** Bubbles rising out of a soda that is about to hop again. */
    fun fizz(at: Vec3) {
        repeat(6) {
            val dx = (random.nextFloat() - 0.5f) * 0.03f
            val dz = (random.nextFloat() - 0.5f) * 0.03f
            emit(WHITE, at + Vec3(dx, 0.02f * it, dz), Vec3(dx * 2f, 0.35f + random.nextFloat() * 0.2f, dz * 2f), 0.6f, 0.014f)
        }
    }

    /** A cola fountain: foam straight up, then raining back around [at]. */
    fun gush(at: Vec3, radius: Float) {
        shock(at, radius)
        repeat(18) {
            val a = random.nextFloat() * TWO_PI
            val out = 0.1f + random.nextFloat() * 0.25f
            emit(WHITE, at + Vec3(0f, 0.12f, 0f), Vec3(cos(a) * out, 0.9f + random.nextFloat() * 0.5f, sin(a) * out), 0.9f, 0.022f, gravity = 2.2f)
        }
    }

    /** A champagne cork flying from [from] to [to] over [seconds]. */
    fun cork(from: Vec3, to: Vec3, seconds: Float) {
        corks += CapFlight(from, to, seconds)
        sparkle(from, 8, WHITE, spread = 0.02f, speed = 0.4f)
    }

    /** A pink thread of sparks between two entangled bottles. */
    fun entangle(a: Vec3, b: Vec3) {
        for (i in 0..8) {
            val u = i / 8f
            val at = a + (b - a) * u + Vec3(0f, sin(u * PI.toFloat()) * 0.08f, 0f)
            emit(PINK, at, Vec3(0f, 0.05f, 0f), 0.5f + u * 0.3f, 0.022f)
        }
    }

    fun shock(at: Vec3, radius: Float) {
        shockwaves += Shock(at, radius, 0.6f)
    }

    /** Confetti over the whole table, for going public and big unlocks. */
    fun celebrate() {
        repeat(90) {
            val at = Vec3((random.nextFloat() * 2f - 1f) * 0.85f, 0.5f + random.nextFloat() * 0.5f, (random.nextFloat() * 2f - 1f) * 0.4f)
            val kind = listOf(GOLD, PINK, WHITE)[it % 3]
            emit(kind, at, Vec3((random.nextFloat() - 0.5f) * 0.3f, -0.1f, (random.nextFloat() - 0.5f) * 0.3f), 2.2f, 0.03f, gravity = 0.15f)
        }
    }

    fun ability(a: Ability) {
        when (a) {
            Ability.SLAM -> shock(Vec3(0f, 0f, 0.3f), 1.2f)
            Ability.RAIN -> repeat(20) { sparkleAround(GOLD) }
            Ability.CHAIN -> repeat(20) { sparkleAround(PINK) }
            else -> Unit
        }
    }

    private fun sparkleAround(kind: Int) {
        val at = Vec3((random.nextFloat() * 2f - 1f) * 0.8f, 0.1f + random.nextFloat() * 0.6f, (random.nextFloat() * 2f - 1f) * 0.4f)
        emit(kind, at, Vec3(0f, 0.15f, 0f), 1.2f, 0.03f)
    }

    // ---------------------------------------------------------------- simulation of effects

    private fun emit(kind: Int, at: Vec3, velocity: Vec3, life: Float, size: Float, gravity: Float = 0f) {
        if (particleCount >= MAX_PARTICLES) return
        val p = particles[particleCount++]
        p.kind = kind
        p.x = at.x
        p.y = at.y
        p.z = at.z
        p.vx = velocity.x
        p.vy = velocity.y
        p.vz = velocity.z
        p.age = 0f
        p.life = life
        p.size = size
        p.gravity = gravity
    }

    private fun stepParticles(dt: Float) {
        for (k in particleKinds) k.begin()
        var i = 0
        while (i < particleCount) {
            val p = particles[i]
            p.age += dt
            if (p.age >= p.life) {
                particles[i] = particles[particleCount - 1]
                particles[particleCount - 1] = p
                particleCount--
                continue
            }
            p.vy -= p.gravity * dt
            p.x += p.vx * dt
            p.y += p.vy * dt
            p.z += p.vz * dt
            val u = p.age / p.life
            val s = p.size * if (p.kind == DUST || p.kind == FLAME) (0.6f + u) * (1f - u * u) else (1f - u) * (0.7f + 0.3f * sin(p.age * 30f))
            particleKinds[p.kind].put(p.x, p.y, p.z, facing(p.x, p.y, p.z), s)
            i++
        }
        for (k in particleKinds) k.end()
    }

    private fun stepFlights(dt: Float) {
        caps.begin()
        val it = flights.iterator()
        while (it.hasNext()) {
            val f = it.next()
            f.t += dt
            val u = (f.t / f.duration).coerceIn(0f, 1f)
            if (u >= 1f) {
                it.remove()
                continue
            }
            val x = f.from.x + (f.to.x - f.from.x) * u
            val z = f.from.z + (f.to.z - f.from.z) * u
            val y = f.from.y + (f.to.y - f.from.y) * u + sin(u * PI.toFloat()) * 0.25f
            caps.put(x, y, z, Rotation.yawTilt(u * 9f, u * 14f))
        }
        caps.end()
    }

    private fun stepCorks(dt: Float) {
        corkKind.begin()
        val it = corks.iterator()
        while (it.hasNext()) {
            val f = it.next()
            f.t += dt
            val u = f.t / f.duration
            if (u >= 1f) {
                it.remove()
                continue
            }
            val x = f.from.x + (f.to.x - f.from.x) * u
            val z = f.from.z + (f.to.z - f.from.z) * u
            val y = f.from.y + (f.to.y - f.from.y) * u + sin(u * PI.toFloat()) * 0.3f
            corkKind.put(x, y, z, Rotation.yawTilt(atan2(f.to.x - f.from.x, f.to.z - f.from.z), u * 20f))
        }
        corkKind.end()
    }

    private fun stepShocks(dt: Float) {
        shocks.begin()
        val it = shockwaves.iterator()
        while (it.hasNext()) {
            val s = it.next()
            s.age += dt
            if (s.age >= s.life) {
                it.remove()
                continue
            }
            val d = s.radius * 2f * (s.age / s.life)
            shocks.put(s.at.x, RING_Y + 0.001f, s.at.z, Rotation.NONE, d, 1f, d)
        }
        shocks.end()
    }

    private fun popup(text: String, style: Int, at: Vec3, size: Float, life: Float = POPUP_LIFE) {
        if (popups.size >= MAX_POPUPS) popups.removeAt(0)
        popups += Popup(text, style, at, size, life)
    }

    private fun stepPopups(dt: Float) {
        for (k in glyphs) k.begin()
        val it = popups.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.age += dt
            if (p.age >= p.life) {
                it.remove()
                continue
            }
            // Rise and swell only at first, then hold still: a resting popup costs no updates.
            if (p.age < POPUP_RISE_TIME) {
                p.pos = p.pos + Vec3(0f, POPUP_RISE * dt, 0f)
                val u = p.age / POPUP_RISE_TIME
                p.scale = 0.6f + 0.4f * (1f - (1f - u) * (1f - u))
            } else {
                p.scale = 1f
            }
            layout(p, p.size * p.scale)
        }
        for (k in glyphs) k.end()
    }

    /** Lays [p]'s characters out left to right across the line facing the player. */
    private fun layout(p: Popup, size: Float) {
        val dx = head.x - p.pos.x
        val dz = head.z - p.pos.z
        val yaw = atan2(dx, dz)
        val rx = cos(yaw)
        val rz = -sin(yaw)
        val rotation = facing(p.pos.x, p.pos.y, p.pos.z)
        val cell = size * assets.glyphAspect
        var width = 0f
        for (ch in p.text) {
            val g = Textures.glyphIndex(ch)
            if (g >= 0) width += assets.glyphAdvance[g] * cell
        }
        var x = -width / 2f
        for (ch in p.text) {
            val g = Textures.glyphIndex(ch)
            if (g < 0) continue
            val advance = assets.glyphAdvance[g] * cell
            val center = x + advance / 2f
            val uv = assets.glyphUv
            glyphs[p.style].put(p.pos.x + rx * center, p.pos.y, p.pos.z + rz * center, rotation, cell, size, size, uv[g * 4], uv[g * 4 + 1], uv[g * 4 + 2], uv[g * 4 + 3])
            x += advance
        }
    }

    private fun facing(x: Float, y: Float, z: Float) = Rotation.facing(head.x - x, head.y - y, head.z - z)

    companion object {
        const val GOLD = 0
        const val WHITE = 1
        const val PINK = 2
        const val FLAME = 3
        const val DUST = 4
        private const val MONEY = 0
        private const val CAPS = 1
        private const val BIG = 2
        private const val MAX_PARTICLES = 140
        private const val MAX_POPUPS = 36
        private const val MAX_SMALL_POPUPS = 7
        private const val MAX_BIG_POPUPS = 6
        private const val MAX_CAP_POPUPS = 5
        private const val MAX_FLIGHTS = 16

        /** Golden bottles in the air or fading at once while it rains, with room to spare. */
        private const val GOLDEN_ROOM = 16

        /** Characters of one popup style on screen at once: a handful of popups of up to eight. */
        private const val GLYPH_ROOM = 64
        private const val POPUP_LIFE = 1.3f
        private const val POPUP_RISE = 0.4f
        private const val POPUP_RISE_TIME = 0.25f
        private const val SHADOW_Y = 0.003f
        private const val RING_Y = 0.004f

        /** The ring texture draws its band at 90% of its radius. */
        private const val RING_DECAL = 1f / 0.9f
        private const val DIVE_DEPTH = 0.15f
        private const val SHELF_SCALE = 1.6f
        private const val TWO_PI = (2.0 * PI).toFloat()
    }
}
