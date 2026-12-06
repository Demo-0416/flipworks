package dev.flipworks.sim

import dev.flipworks.sim.Rules.abilityAvailable
import dev.flipworks.sim.Rules.botCost
import dev.flipworks.sim.Rules.botInterval
import dev.flipworks.sim.Rules.botMax
import dev.flipworks.sim.Rules.botRadius
import dev.flipworks.sim.Rules.capsPerPop
import dev.flipworks.sim.Rules.comboMultiplier
import dev.flipworks.sim.Rules.comboWindow
import dev.flipworks.sim.Rules.doubleSpinChance
import dev.flipworks.sim.Rules.globalMultiplier
import dev.flipworks.sim.Rules.goldenChance
import dev.flipworks.sim.Rules.headstandChance
import dev.flipworks.sim.Rules.ipoReady
import dev.flipworks.sim.Rules.ipoShares
import dev.flipworks.sim.Rules.knockChance
import dev.flipworks.sim.Rules.maxChain
import dev.flipworks.sim.Rules.maxCharges
import dev.flipworks.sim.Rules.offlineFactor
import dev.flipworks.sim.Rules.palmRadius
import dev.flipworks.sim.Rules.popChance
import dev.flipworks.sim.Rules.power
import dev.flipworks.sim.Rules.rechargeSeconds
import dev.flipworks.sim.Rules.ringRadius
import dev.flipworks.sim.Rules.skillAvailable
import dev.flipworks.sim.Rules.tierCost
import dev.flipworks.sim.Rules.tierMultiplier
import dev.flipworks.sim.Rules.upgradeAvailable
import dev.flipworks.sim.Rules.uprightChance
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * The game: bottles on the table, helper bots, abilities and the shop, all in table space. The
 * session feeds it input and reads [events] after every [update]; nothing here touches Android.
 */
class Workshop(val ledger: Ledger, private val random: Random = Random.Default) {
    val bottles = ArrayList<Bottle>()
    val bots = ArrayList<Bot>()
    val events = ArrayList<Event>()

    /** Scratch for [Footprint.gap], which runs for every pair of neighbours on each landing. */
    private val away = FloatArray(2)
    private val byId = HashMap<Int, Bottle>()
    private var nextId = 1

    var time = 0.0
        private set

    /** Where the player's ring touches the tabletop, and whether it is pressed. */
    var ringAt: Vec3? = null
    var pressed = false

    /** Hands sweeping across the tabletop this frame. */
    val palms = ArrayList<Vec3>()

    /** Seconds left on each ability's effect. */
    val active = FloatArray(Ability.entries.size)

    /** Seconds accumulated toward each ability's next charge. */
    val recharge = FloatArray(Ability.entries.size)

    /** Where the whirlwind is while it blows. */
    var whirlAt: Vec3? = null
        private set

    /** The bowling ball's center while it rolls. */
    var ball: Vec3? = null
        private set

    var combo = 0
        private set

    var comboLeft = 0f
        private set

    /** Smoothed income per second, everything included. */
    var incomeRate = 0.0
        private set

    private var whirlTime = 0f
    private var ballTime = 0f
    private var ballLane = 0f
    private var rainTimer = 0f
    private var incomeAcc = 0.0
    private var botAcc = 0.0
    private var rateTimer = 0f
    private var achievementTimer = 0f
    private var autoTimer = 0f

    /** The ability behind whatever is being launched right now; null for hands and helpers. */
    private var casting: Ability? = null

    /** What each ability's latest cast has earned so far, reported once its last bottle lands. */
    private val payoff = DoubleArray(Ability.entries.size)

    /** What each ability's last finished cast earned, for its card. */
    val lastPayoff = DoubleArray(Ability.entries.size)
    private val payoffPending = BooleanArray(Ability.entries.size)
    private val castAt = DoubleArray(Ability.entries.size)

    init {
        for (a in Ability.entries) if (ledger.unlocked(a)) ledger.charges[a.ordinal] = ledger.charges[a.ordinal].coerceIn(0, ledger.maxCharges())
        layout()
    }

    /** Lays the owned bottles and bots out on a fresh table. */
    private fun layout() {
        for (t in Tier.entries) repeat(ledger.owned(t)) { place(t) }
        repeat(ledger.bots) { addBot() }
    }

    private fun place(t: Tier): Bottle {
        val spot = dropSpot()
        val pose = if (random.nextFloat() < 0.6f) Pose.UPRIGHT else Pose.SIDE
        return add(Bottle(nextId++, t, spot.x, spot.z, random.nextFloat() * TAU, pose).also { it.restTilt = pose.tilt })
    }

    private fun add(b: Bottle): Bottle {
        bottles += b
        byId[b.id] = b
        return b
    }

    private fun addBot() {
        bots += Bot(bots.size, Vec3(randomX(), Bot.HOVER_Y, -Table.HALF_D - 0.05f)).also { it.cooldown = random.nextFloat() * 1.5f }
    }

    fun bottle(id: Int): Bottle? = byId[id]

    // ---------------------------------------------------------------- frame

    fun update(dt: Float) {
        time += dt
        ledger.playSeconds += dt
        abilities(dt)
        handFlips()
        for (bot in bots) botStep(bot, dt)
        bottleSteps(dt)
        if (comboLeft > 0f) {
            comboLeft -= dt
            if (comboLeft <= 0f) combo = 0
        }
        rates(dt)
        achievementTimer -= dt
        if (achievementTimer <= 0f) {
            achievementTimer = 0.5f
            checkAchievements()
        }
        autoCast(dt)
    }

    private fun handFlips() {
        val ring = ringAt
        if (pressed && ring != null) flipAround(ring, ledger.ringRadius(), Source.HAND)
        if (palms.isNotEmpty()) {
            val r = ledger.palmRadius()
            for (p in palms) flipAround(p, r, Source.HAND)
        }
    }

    private fun flipAround(center: Vec3, radius: Float, source: Source, luck: Double = 0.0, bonus: Double = 1.0): Int {
        var n = 0
        for (i in bottles.indices) {
            val b = bottles[i]
            if (b.flippable && b.distanceTo(center.x, center.z) <= radius) {
                flip(b, source, luck, bonus)
                n++
            }
        }
        return n
    }

    private fun bottleSteps(dt: Float) {
        var i = 0
        while (i < bottles.size) {
            val b = bottles[i]
            if (b.cooldown > 0f) b.cooldown -= dt
            b.age += dt
            val m = b.motion
            if (m != null) {
                b.t += dt
                when (m) {
                    is Flight -> if (b.t >= m.total) land(b, m)
                    is Roll -> rollStep(b, m)
                }
            } else if (b.ephemeral && b.fade > 0f) {
                b.fade -= dt
                if (b.fade <= 0f) {
                    byId.remove(b.id)
                    bottles[i] = bottles[bottles.size - 1]
                    bottles.removeAt(bottles.size - 1)
                    continue
                }
            }
            i++
        }
    }

    private fun rates(dt: Float) {
        rateTimer += dt
        if (rateTimer < RATE_WINDOW) return
        incomeRate = incomeRate * 0.75 + incomeAcc / rateTimer * 0.25
        if (bots.isNotEmpty()) ledger.botRate = ledger.botRate * 0.9 + botAcc / rateTimer * 0.1
        incomeAcc = 0.0
        botAcc = 0.0
        rateTimer = 0f
    }

    // ---------------------------------------------------------------- flips

    private fun roll(luck: Double): Pose {
        val r = random.nextDouble()
        val up = (ledger.uprightChance() + luck).coerceAtMost(Rules.MAX_UPRIGHT)
        val head = ledger.headstandChance()
        return when {
            r < head -> Pose.HEADSTAND
            r < head + up -> Pose.UPRIGHT
            else -> Pose.SIDE
        }
    }

    /**
     * Throws [b] into an end-over-end hop that lands in a pose rolled now. A hop set off by a knock
     * is [low], carries its [chain] link and drifts by [push] instead of a random step; [delay]
     * holds it in place first, as when a cork is still on its way.
     */
    fun flip(
        b: Bottle,
        source: Source,
        luck: Double = 0.0,
        bonus: Double = 1.0,
        forced: Pose? = null,
        chain: Int = 0,
        push: Vec3? = null,
        delay: Float = 0f,
        low: Boolean = false,
    ) {
        if (b.airborne || b.ephemeral) return
        val outcome = forced ?: roll(luck + traitLuck(b))
        val double = forced == null && source != Source.ABILITY && chain == 0 && random.nextDouble() < ledger.doubleSpinChance()
        val start = b.center()
        val step = push ?: Vec3(jitter(0.07f), 0f, jitter(0.07f))
        val spot = pickSpot(b.x + step.x, b.z + step.z)
        val to = Vec3(spot.x, outcome.centerY, spot.z)
        val vy =
            when {
                double -> 2.9f + random.nextFloat() * 0.3f
                low -> 1.25f + random.nextFloat() * 0.35f
                else -> 1.8f + random.nextFloat() * 0.5f
            }
        val duration = Flight.airTime(vy, start.y, to.y)
        val dir = if (random.nextBoolean()) 1f else -1f
        val tilt = b.tilt()
        val target = if (outcome == Pose.SIDE && random.nextBoolean()) outcome.tilt + PI.toFloat() else outcome.tilt
        val yaw = b.yaw + jitter(0.6f)
        val flight = Flight(start, to, duration, tilt, Flight.spinTarget(tilt, target, dir, if (double) 1 else 0), b.yaw, yaw, delay, b.restSpin)
        launch(b, flight, outcome, source, bonus)
        b.double = double
        b.chain = chain
    }

    /** Luck a bottle brings to its own roll: its trait, and a star bottle resting nearby. */
    private fun traitLuck(b: Bottle): Double {
        var luck = if (b.tier.trait == Trait.STEADY) STEADY_LUCK else 0.0
        if (ledger.owned(Tier.NEBULA) > 0) {
            for (o in bottles) {
                if (o !== b && o.tier.trait == Trait.PULL && o.resting && o.distanceTo(b) < PULL_RADIUS) {
                    luck += PULL_LUCK
                    break
                }
            }
        }
        return luck
    }

    private fun launch(b: Bottle, motion: Motion, outcome: Pose, source: Source, bonus: Double) {
        b.motion = motion
        b.t = 0f
        b.outcome = outcome
        b.source = source
        b.ability = casting
        b.bonus = bonus
        b.double = false
        b.rocket = false
        b.chain = 0
        ledger.flips++
        events += Event.Flipped(b)
    }

    private fun land(b: Bottle, flight: Flight) {
        val end = flight.position(flight.total)
        b.motion = null
        b.x = end.x
        b.z = end.z
        b.pose = b.outcome
        b.yaw = flight.yawTo
        b.restTilt = flight.tiltTo.mod(TAU)
        b.age = 0f
        b.cooldown = if (b.source == Source.HAND) HAND_COOLDOWN else OTHER_COOLDOWN
        b.rocket = false
        var payout = 0.0
        var caps = 0.0
        var luckyGold = false
        if (b.pose != Pose.SIDE) {
            var mult = ledger.tierMultiplier(b.tier) * ledger.globalMultiplier() * b.bonus
            if (b.pose == Pose.HEADSTAND) mult *= Rules.HEADSTAND_PAYS
            if (b.double) mult *= Rules.DOUBLE_PAYS
            if (!b.ephemeral && random.nextDouble() < ledger.goldenChance()) {
                luckyGold = true
                mult *= Rules.GOLDEN_PAYS
                ledger.goldens++
            }
            if (b.source == Source.HAND) {
                combo++
                comboLeft = ledger.comboWindow()
                if (combo > ledger.bestCombo) ledger.bestCombo = combo
                mult *= ledger.comboMultiplier(combo)
            }
            payout = b.tier.value * mult
            earn(payout)
            b.ability?.let {
                payoff[it.ordinal] += payout
                ledger.abilityEarned += payout
            }
            if (b.source == Source.BOT) botAcc += payout
            ledger.uprights++
            if (b.pose == Pose.HEADSTAND) ledger.headstands++
            if (ledger.recycler && random.nextDouble() < ledger.popChance()) {
                caps = ledger.capsPerPop(b.tier) * if (b.golden || luckyGold) 3.0 else 1.0
                ledger.caps += caps
                ledger.capsEarned += caps
            }
        }
        events += Event.Landed(b, b.pose, payout, caps, if (b.source == Source.HAND) combo else 0, luckyGold)
        if (b.ephemeral) {
            b.fade = EPHEMERAL_FADE
            return
        }
        // Whatever this landing knocks over or sets off was the work of the same ability.
        on(b.ability) {
            collide(b)
            trait(b)
        }
    }

    private inline fun on(ability: Ability?, block: () -> Unit) {
        val was = casting
        casting = ability
        try {
            block()
        } finally {
            casting = was
        }
    }

    // ---------------------------------------------------------------- knocks and traits

    /**
     * A landing bottle bumps every resting neighbour it comes down on: each may be knocked into a
     * hop of its own, one link further down the chain, and the rest are slid clear of it.
     */
    private fun collide(b: Bottle) {
        val chainReaction = active[Ability.CHAIN.ordinal] > 0f
        val next = b.chain + 1
        val canKnock = next <= if (chainReaction) CHAIN_LIMIT else ledger.maxChain()
        // A bottle falling over sweeps further than one landing on its base.
        val reach = if (b.pose == Pose.SIDE) SIDE_KNOCK_GAP else KNOCK_GAP
        var hits: ArrayList<Bottle>? = null
        for (o in bottles) {
            if (o === b || !o.resting || !near(b, o)) continue
            if (Footprint.gap(o, b, away) >= reach) continue
            val knocked = canKnock && o.cooldown <= 0f && (chainReaction || o.tier.trait == Trait.LIGHT || random.nextDouble() < ledger.knockChance())
            if (knocked) (hits ?: ArrayList<Bottle>().also { hits = it }) += o
        }
        val hit = hits
        if (hit != null) {
            // Knocks only the chain reaction forced are its doing, and pay its bonus.
            if (chainReaction) on(casting ?: Ability.CHAIN) { for (o in hit) knock(o, b.x, b.z, b.source, next, extra = CHAIN_PAYS) } else for (o in hit) knock(o, b.x, b.z, b.source, next)
        }
        settle(b)
    }

    /** Whether two bottles are close enough that their footprints could touch: a cheap first test. */
    private fun near(a: Bottle, b: Bottle): Boolean {
        val dx = a.x - b.x
        val dz = a.z - b.z
        return dx * dx + dz * dz < NEAR * NEAR
    }

    /** Knocks [o] into a low hop away from ([fromX], [fromZ]), paying more the further down the chain. */
    private fun knock(o: Bottle, fromX: Float, fromZ: Float, source: Source, chain: Int, luck: Double = 0.0, extra: Double = 1.0, delay: Float = KNOCK_DELAY) {
        val dx = o.x - fromX
        val dz = o.z - fromZ
        val d = sqrt(dx * dx + dz * dz)
        val push = if (d > 1e-4f) Vec3(dx / d * KNOCK_PUSH, 0f, dz / d * KNOCK_PUSH) else null
        flip(o, source, luck = luck, bonus = chainBonus(chain) * extra, chain = chain, push = push, delay = delay, low = true)
        if (o.airborne) events += Event.Knocked(o, chain)
    }

    private fun chainBonus(chain: Int) = 1.0 + Rules.KNOCK_BONUS * chain

    /**
     * Slides [b], which just came to rest, clear of every resting bottle its footprint overlaps. A
     * few passes settle the case where clearing one neighbour pushes it into another.
     */
    private fun settle(b: Bottle) {
        repeat(SETTLE_PASSES) {
            var moved = false
            for (o in bottles) {
                if (o === b || !o.resting || !near(b, o)) continue
                val gap = Footprint.gap(b, o, away)
                if (gap >= 0f) continue
                b.x = Table.clampX(b.x - away[0] * (gap - SETTLE_MARGIN))
                b.z = Table.clampZ(b.z - away[1] * (gap - SETTLE_MARGIN))
                moved = true
            }
            if (!moved) return
        }
    }

    /** What the landed bottle's kind sets off. */
    private fun trait(b: Bottle) {
        val next = b.chain + 1
        if (next > CHAIN_LIMIT) return
        when (b.tier.trait) {
            Trait.FIZZ ->
                if (b.pose == Pose.UPRIGHT && random.nextFloat() < FIZZ_CHANCE) {
                    events += Event.Fizzed(b)
                    flip(b, b.source, luck = FIZZ_LUCK, bonus = chainBonus(next), chain = next, push = Vec3(jitter(0.03f), 0f, jitter(0.03f)), delay = FIZZ_DELAY, low = true)
                }
            Trait.ROLL -> if (b.pose == Pose.SIDE && random.nextFloat() < ROLL_CHANCE) startRoll(b)
            Trait.GUSH ->
                if (b.pose == Pose.UPRIGHT && random.nextFloat() < GUSH_CHANCE) {
                    events += Event.Gushed(Vec3(b.x, 0f, b.z))
                    for (o in bottles.toList()) {
                        if (o !== b && o.resting && o.cooldown <= 0f && o.distanceTo(b) < GUSH_RADIUS) knock(o, b.x, b.z, b.source, next)
                    }
                }
            Trait.CORK ->
                if (b.pose == Pose.UPRIGHT && random.nextFloat() < CORK_CHANCE) {
                    val target = pickResting(exclude = b, minDistance = CORK_MIN_DISTANCE) ?: return
                    events += Event.Corked(Vec3(b.x, BottleSize.HEIGHT, b.z), target, CORK_SECONDS)
                    knock(target, b.x, b.z, b.source, next, luck = CORK_LUCK, extra = CORK_PAYS, delay = CORK_SECONDS)
                }
            Trait.ENTANGLE ->
                if (b.pose != Pose.SIDE && random.nextFloat() < ENTANGLE_CHANCE) {
                    val other = pickResting(exclude = b, minDistance = 0f) ?: return
                    events += Event.Entangled(b, other)
                    flip(other, b.source, bonus = chainBonus(next), forced = b.pose, chain = next, delay = ENTANGLE_DELAY, low = true)
                }
            Trait.LIGHT, Trait.STEADY, Trait.PULL -> Unit
        }
    }

    /** The priciest of a few resting bottles picked at random, at least [minDistance] from [exclude]. */
    private fun pickResting(exclude: Bottle, minDistance: Float): Bottle? {
        if (bottles.size < 2) return null
        var best: Bottle? = null
        repeat(8) {
            val o = bottles[random.nextInt(bottles.size)]
            if (o === exclude || !o.flippable) return@repeat
            if (o.distanceTo(exclude) < minDistance) return@repeat
            val current = best
            if (current == null || o.tier > current.tier) best = o
        }
        return best
    }

    /** Sets a lying bottle rolling across its own axis, which runs along its heading. */
    private fun startRoll(b: Bottle) {
        val side = sin(b.restTilt)
        val ax = sin(b.yaw) * side
        val az = cos(b.yaw) * side
        val dir = if (random.nextBoolean()) 1f else -1f
        val distance = ROLL_MIN + random.nextFloat() * ROLL_EXTRA
        val from = Vec3(b.x, Pose.SIDE.centerY, b.z)
        val to = Vec3(Table.clampX(b.x + az * dir * distance), Pose.SIDE.centerY, Table.clampZ(b.z - ax * dir * distance))
        // Rolling without slipping turns it about its axis by the distance over its radius.
        b.motion = Roll(from, to, ROLL_SECONDS, b.restTilt, b.yaw, b.restSpin, -dir / BottleSize.RADIUS)
        b.t = 0f
        b.outcome = Pose.SIDE
        events += Event.Rolled(b)
    }

    private fun rollStep(b: Bottle, m: Roll) {
        val p = m.position(b.t)
        b.x = p.x
        b.z = p.z
        val next = b.chain + 1
        if (next <= CHAIN_LIMIT) {
            on(b.ability) {
                for (o in bottles.toList()) {
                    if (o !== b && o.resting && o.cooldown <= 0f && near(b, o) && Footprint.gap(o, b, away) < ROLL_HIT) knock(o, p.x, p.z, b.source, next)
                }
            }
        }
        if (b.t >= m.total) {
            b.motion = null
            b.x = m.to.x
            b.z = m.to.z
            b.restSpin = m.spin(m.total)
            b.cooldown = OTHER_COOLDOWN
            settle(b)
        }
    }

    private fun earn(amount: Double) {
        ledger.money += amount
        ledger.runEarned += amount
        ledger.totalEarned += amount
        incomeAcc += amount
    }

    /** A landing spot near ([x], [z]) on the table, the least crowded of a few tries. */
    private fun pickSpot(x: Float, z: Float): Vec3 {
        var best = Vec3(Table.clampX(x), 0f, Table.clampZ(z))
        var bestCrowd = crowd(best)
        var tries = 0
        while (bestCrowd > 0 && tries < 4) {
            val c = Vec3(Table.clampX(x + jitter(0.1f)), 0f, Table.clampZ(z + jitter(0.1f)))
            val n = crowd(c)
            if (n < bestCrowd) {
                best = c
                bestCrowd = n
            }
            tries++
        }
        return best
    }

    private fun crowd(p: Vec3): Int {
        var n = 0
        for (b in bottles) if (b.motion == null && b.distanceTo(p.x, p.z) < CROWD_RADIUS) n++
        return n
    }

    // ---------------------------------------------------------------- bots

    private fun botStep(bot: Bot, dt: Float) {
        if (bot.dive >= 0f) {
            bot.dive += dt / Bot.DIVE_SECONDS
            if (!bot.flicked && bot.dive >= 0.5f) {
                bot.flicked = true
                val hit = flipAround(bot.pos, ledger.botRadius(), Source.BOT)
                if (hit == 0) bottle(bot.target)?.takeIf { it.flippable }?.let { flip(it, Source.BOT) }
                events += Event.BotFlick(bot)
            }
            if (bot.dive >= 1f) {
                bot.dive = -1f
                bot.target = -1
                bot.cooldown = ledger.botInterval() * (0.8f + 0.4f * random.nextFloat())
            }
            return
        }
        if (bot.cooldown > 0f) {
            bot.cooldown -= dt
            return
        }
        val target = bottle(bot.target)?.takeIf { it.flippable } ?: pickTarget()?.also { bot.target = it.id }
        if (target == null) {
            bot.cooldown = 0.5f
            return
        }
        val goal = Vec3(target.x, Bot.HOVER_Y, target.z)
        val d = goal - bot.pos
        val dist = d.length()
        val step = Bot.SPEED * dt
        if (dist <= maxOf(step, 0.012f)) {
            bot.pos = goal
            bot.dive = 0f
            bot.flicked = false
        } else {
            bot.pos = bot.pos + d * (step / dist)
        }
    }

    /** A random flippable bottle; with [Skill.BOT_TASTE], the priciest of several samples. */
    private fun pickTarget(): Bottle? {
        if (bottles.isEmpty()) return null
        val picky = ledger.level(Skill.BOT_TASTE) > 0
        var best: Bottle? = null
        for (k in 0 until if (picky) 8 else 4) {
            val b = bottles[random.nextInt(bottles.size)]
            if (!b.flippable) continue
            if (!picky) return b
            val current = best
            if (current == null || b.tier > current.tier) best = b
        }
        return best
    }

    // ---------------------------------------------------------------- abilities

    private fun abilities(dt: Float) {
        for (a in Ability.entries) {
            val i = a.ordinal
            if (!ledger.unlocked(a)) continue
            if (ledger.charges[i] < ledger.maxCharges()) {
                recharge[i] += dt
                if (recharge[i] >= ledger.rechargeSeconds(a)) {
                    recharge[i] = 0f
                    ledger.charges[i]++
                }
            } else {
                recharge[i] = 0f
            }
            if (active[i] > 0f) {
                active[i] -= dt
                on(a) { tick(a, dt) }
                if (active[i] <= 0f) {
                    active[i] = 0f
                    end(a)
                }
            }
            if (payoffPending[i] && active[i] <= 0f && time - castAt[i] > PAYOFF_SETTLE && bottles.none { it.airborne && it.ability == a }) reportPayoff(a)
        }
    }

    private fun reportPayoff(a: Ability) {
        payoffPending[a.ordinal] = false
        events += Event.Payoff(a, payoff[a.ordinal])
        lastPayoff[a.ordinal] = payoff[a.ordinal]
        payoff[a.ordinal] = 0.0
    }

    fun canCast(a: Ability) = ledger.unlocked(a) && ledger.charges[a.ordinal] > 0 && active[a.ordinal] <= 0f

    fun cast(a: Ability): Boolean {
        if (!canCast(a)) return false
        ledger.charges[a.ordinal]--
        ledger.casts++
        if (payoffPending[a.ordinal]) reportPayoff(a)
        payoffPending[a.ordinal] = true
        castAt[a.ordinal] = time
        if (ledger.level(Skill.RALLY) > 0) for (bot in bots) bot.cooldown = 0f
        on(a) { launchAbility(a) }
        events += Event.Cast(a)
        return true
    }

    private fun launchAbility(a: Ability) {
        val p = ledger.power()
        when (a) {
            Ability.SLAM -> {
                for (b in bottles.toList()) flip(b, Source.ABILITY, luck = 0.3 * p, bonus = SLAM_PAYS)
                events += Event.Slam
            }
            Ability.WHIRL -> {
                whirlTime = 0f
                active[a.ordinal] = a.duration * p
            }
            Ability.RAIN -> {
                rainTimer = 0f
                active[a.ordinal] = a.duration * p
            }
            Ability.BOWLING -> {
                ballTime = 0f
                ballLane = busiestLane()
                active[a.ordinal] = a.duration
                award(Achievement.BOWLING, true)
            }
            Ability.CHAIN -> active[a.ordinal] = a.duration * p
            Ability.ROCKET -> rockets(p)
        }
    }

    /** Spends caps to fill every charge of [a] right away. */
    fun refill(a: Ability): Boolean {
        if (!ledger.unlocked(a) || ledger.charges[a.ordinal] >= ledger.maxCharges() || ledger.caps < a.refillCost) return false
        ledger.caps -= a.refillCost
        ledger.charges[a.ordinal] = ledger.maxCharges()
        recharge[a.ordinal] = 0f
        return true
    }

    private fun tick(a: Ability, dt: Float) {
        when (a) {
            Ability.WHIRL -> {
                whirlTime += dt
                val at = Vec3(0.66f * sin(whirlTime * 0.8f), 0f, 0.27f * sin(whirlTime * 1.9f + 1f))
                whirlAt = at
                flipAround(at, WHIRL_RADIUS * sqrt(ledger.power()), Source.ABILITY, luck = 0.1, bonus = WHIRL_PAYS)
            }
            Ability.RAIN -> {
                rainTimer -= dt
                while (rainTimer <= 0f) {
                    rainTimer += 1f / (RAIN_PER_SECOND * ledger.power())
                    goldenDrop()
                }
            }
            Ability.BOWLING -> {
                ballTime += dt
                val u = ballTime / a.duration
                val start = -Table.HALF_W - BALL_RADIUS
                val at = Vec3(start + u * -2f * start, BALL_RADIUS, ballLane)
                ball = at
                strike(at)
            }
            else -> Unit
        }
    }

    /** The row of the table with the most bottles near it, for the bowling ball to roll down. */
    private fun busiestLane(): Float {
        var best = 0f
        var bestCount = -1
        var z = -Table.HALF_D + Table.MARGIN + 0.04f
        while (z <= Table.HALF_D - Table.MARGIN) {
            val count = bottles.count { it.resting && kotlin.math.abs(it.z - z) < LANE_HALF_WIDTH }
            if (count > bestCount) {
                best = z
                bestCount = count
            }
            z += 0.06f
        }
        return best
    }

    private fun strike(at: Vec3) {
        val reach = BALL_RADIUS + BALL_REACH * sqrt(ledger.power())
        var count = 0
        for (o in bottles) {
            if (!o.flippable || o.distanceTo(at.x, at.z) >= reach) continue
            // Bottles fly ahead of the ball and out to the side it caught them on.
            val side = if (o.z >= at.z) 1f else -1f
            flip(o, Source.ABILITY, luck = BOWL_LUCK, bonus = BOWL_PAYS * ledger.power(), push = Vec3(0.08f + random.nextFloat() * 0.06f, 0f, side * (0.04f + random.nextFloat() * 0.05f)))
            count++
        }
        if (count > 0) events += Event.Strike(at, count)
    }

    private fun end(a: Ability) {
        when (a) {
            Ability.WHIRL -> whirlAt = null
            Ability.BOWLING -> ball = null
            else -> Unit
        }
        events += Event.Ended(a)
    }

    private fun goldenDrop() {
        val tier = Tier.entries.last { ledger.owned(it) > 0 }
        val spot = Vec3(randomX(), 0f, randomZ())
        val b = Bottle(nextId++, tier, spot.x, spot.z, random.nextFloat() * TAU, Pose.UPRIGHT)
        b.golden = true
        b.ephemeral = true
        add(b)
        val from = Vec3(spot.x, 1.4f + random.nextFloat() * 0.4f, spot.z)
        val to = Vec3(spot.x, Pose.UPRIGHT.centerY, spot.z)
        val duration = sqrt(2f * (from.y - to.y) / GRAVITY)
        launch(b, Flight(from, to, duration, 0f, Flight.spinTarget(0f, 0f, 1f, 1), b.yaw, b.yaw), Pose.UPRIGHT, Source.ABILITY, RAIN_PAYS * ledger.power())
        ledger.flips--
        events += Event.Spawned(b)
    }

    private fun rockets(p: Float) {
        for (b in bottles) {
            if (b.motion != null || b.ephemeral) continue
            val start = b.center()
            val to = Vec3(b.x, Pose.UPRIGHT.centerY, b.z)
            val tilt = b.tilt()
            val delay = (b.x + Table.HALF_W) / (2f * Table.HALF_W) * 0.8f + random.nextFloat() * 0.1f
            val duration = 2.4f + random.nextFloat() * 0.4f
            launch(b, Flight(start, to, duration, tilt, Flight.spinTarget(tilt, 0f, 1f, 2), b.yaw, b.yaw, delay), Pose.UPRIGHT, Source.ABILITY, ROCKET_PAYS * p)
            b.rocket = true
        }
    }

    private fun autoCast(dt: Float) {
        if (!ledger.autoCast) return
        autoTimer -= dt
        if (autoTimer > 0f) return
        autoTimer = 1.5f
        Ability.entries.firstOrNull { canCast(it) && ledger.charges[it.ordinal] >= ledger.maxCharges() }?.let { cast(it) }
    }

    // ---------------------------------------------------------------- shop

    fun buyTier(t: Tier): Boolean {
        if (!ledger.visible(t) || ledger.owned(t) >= t.max) return false
        if (!spend(ledger.tierCost(t))) return false
        ledger.owned[t.ordinal]++
        val spot = dropSpot()
        val b = add(Bottle(nextId++, t, spot.x, spot.z, random.nextFloat() * TAU, Pose.UPRIGHT))
        val from = Vec3(spot.x, 0.7f, spot.z)
        val to = Vec3(spot.x, Pose.UPRIGHT.centerY, spot.z)
        launch(b, Flight(from, to, sqrt(2f * (from.y - to.y) / GRAVITY), 0f, TAU, b.yaw, b.yaw), Pose.UPRIGHT, Source.ABILITY, 1.0)
        ledger.flips--
        events += Event.Spawned(b)
        return true
    }

    fun buyBot(): Boolean {
        if (ledger.bots >= ledger.botMax() || !spend(ledger.botCost())) return false
        ledger.bots++
        addBot()
        return true
    }

    fun buyRecycler(): Boolean {
        if (ledger.recycler || !spend(Rules.RECYCLER_COST)) return false
        ledger.recycler = true
        ledger.skills[Skill.ROOT.ordinal] = 1
        return true
    }

    fun buyUpgrade(u: Upgrade): Boolean {
        val level = ledger.level(u)
        if (level >= u.max || !ledger.upgradeAvailable(u) || !spend(u.cost(level))) return false
        ledger.upgrades[u.ordinal]++
        return true
    }

    fun buySkill(s: Skill): Boolean {
        val level = ledger.level(s)
        if (s == Skill.ROOT || level >= s.max || !ledger.skillAvailable(s)) return false
        val cost = s.cost(level)
        if (ledger.caps < cost) return false
        ledger.caps -= cost
        ledger.skills[s.ordinal]++
        return true
    }

    fun unlockAbility(a: Ability): Boolean {
        if (ledger.unlocked(a) || !ledger.abilityAvailable(a) || !spend(a.unlockCost)) return false
        ledger.abilities[a.ordinal] = true
        ledger.charges[a.ordinal] = ledger.maxCharges()
        return true
    }

    private fun spend(cost: Double): Boolean {
        if (ledger.money < cost) return false
        ledger.money -= cost
        return true
    }

    /**
     * Goes public: trades this run's bottles, bots and money upgrades for shares that raise all
     * income for good. Caps, the skill tree, abilities and records stay.
     */
    fun goPublic(): Boolean {
        if (!ledger.ipoReady()) return false
        val gained = ledger.ipoShares()
        ledger.shares += gained
        ledger.ipos++
        ledger.money = 0.0
        ledger.runEarned = 0.0
        ledger.owned.fill(0)
        ledger.owned[Tier.WATER.ordinal] = 1
        ledger.bots = 0
        ledger.botRate = 0.0
        ledger.upgrades.fill(0)
        incomeRate = 0.0
        incomeAcc = 0.0
        botAcc = 0.0
        for (a in Ability.entries) if (ledger.unlocked(a)) ledger.charges[a.ordinal] = ledger.maxCharges()
        active.fill(0f)
        whirlAt = null
        ball = null
        combo = 0
        bottles.clear()
        byId.clear()
        bots.clear()
        layout()
        events += Event.WentPublic(gained)
        return true
    }

    /** Pays what the bots earned while the game was closed; returns the amount. */
    fun payOffline(nowMillis: Long): Double {
        val saved = ledger.savedAt
        if (saved <= 0L || ledger.bots == 0) return 0.0
        val seconds = ((nowMillis - saved) / 1000.0).coerceIn(0.0, Rules.OFFLINE_CAP_SECONDS)
        val amount = ledger.botRate * seconds * ledger.offlineFactor()
        if (amount > 0.0) {
            ledger.money += amount
            ledger.runEarned += amount
            ledger.totalEarned += amount
        }
        return amount
    }

    // ---------------------------------------------------------------- achievements

    private fun award(a: Achievement, done: Boolean) {
        if (done && !ledger.has(a)) {
            ledger.achievements[a.ordinal] = true
            events += Event.Unlocked(a)
        }
    }

    private fun checkAchievements() {
        val l = ledger
        award(Achievement.FIRST_STAND, l.uprights > 0)
        award(Achievement.FLIPS_100, l.flips >= 100)
        award(Achievement.FLIPS_10K, l.flips >= 10_000)
        award(Achievement.FLIPS_100K, l.flips >= 100_000)
        award(Achievement.HEADSTAND, l.headstands > 0)
        award(Achievement.GOLDEN, l.goldens > 0)
        award(Achievement.COMBO_25, l.bestCombo >= 25)
        award(Achievement.COMBO_75, l.bestCombo >= 75)
        award(Achievement.EARN_1M, l.totalEarned >= 1e6)
        award(Achievement.EARN_1B, l.totalEarned >= 1e9)
        award(Achievement.EARN_1T, l.totalEarned >= 1e12)
        award(Achievement.FIRST_BOT, l.bots > 0)
        award(Achievement.BOTS_25, l.bots >= 25)
        award(Achievement.BOTS_50, l.bots >= 50)
        award(Achievement.RECYCLER, l.recycler)
        award(Achievement.CAPS_100K, l.capsEarned >= 1e5)
        award(Achievement.ALL_ABILITIES, Ability.entries.all { l.unlocked(it) })
        award(Achievement.SKILL_TREE, l.skillLevels >= Skill.totalLevels)
        award(Achievement.QUANTUM, l.owned(Tier.QUANTUM) > 0)
        award(Achievement.COLLECTOR, Tier.entries.all { l.owned(it) >= it.max })
        award(Achievement.IPO, l.ipos > 0)
    }

    private fun jitter(r: Float) = (random.nextFloat() * 2f - 1f) * r

    /**
     * New bottles gather in the middle of the near half of the table, so the first few sit under
     * one sweep of the ring instead of scattering out of reach.
     */
    private fun dropSpot(): Vec3 = pickSpot(gaussian() * DROP_SPREAD_X, DROP_Z + gaussian() * DROP_SPREAD_Z)

    private fun gaussian(): Float {
        var sum = 0f
        repeat(4) { sum += random.nextFloat() }
        return (sum - 2f) * 1.73f
    }

    private fun randomX() = (random.nextFloat() * 2f - 1f) * (Table.HALF_W - Table.MARGIN)

    private fun randomZ() = (random.nextFloat() * 2f - 1f) * (Table.HALF_D - Table.MARGIN)

    companion object {
        const val DROP_SPREAD_X = 0.28f
        const val DROP_SPREAD_Z = 0.13f
        const val DROP_Z = 0.06f
        const val HAND_COOLDOWN = 0.25f
        const val OTHER_COOLDOWN = 0.35f
        const val CROWD_RADIUS = 0.05f
        const val RATE_WINDOW = 0.5f
        const val EPHEMERAL_FADE = 1.2f
        const val WHIRL_RADIUS = 0.15f
        const val RAIN_PER_SECOND = 5f
        const val RAIN_PAYS = 2.0
        const val ROCKET_PAYS = 5.0
        const val SLAM_PAYS = 3.0
        const val WHIRL_PAYS = 1.5
        const val CHAIN_PAYS = 1.5

        /** Seconds after a cast before its payoff may be reported, so its first bottles are up. */
        const val PAYOFF_SETTLE = 0.5

        /** A landing knocks neighbours whose footprints come this close to its own (m). */
        const val KNOCK_GAP = 0.007f
        const val SIDE_KNOCK_GAP = 0.015f

        /** Centers further apart than this cannot have touching footprints: a bottle's length and a bit. */
        const val NEAR = BottleSize.HEIGHT + 0.01f

        /** Settled bottles are left this much clear of each other (m). */
        const val SETTLE_MARGIN = 0.002f
        const val SETTLE_PASSES = 3
        const val KNOCK_PUSH = 0.07f
        const val KNOCK_DELAY = 0.05f

        /** No chain runs longer than this, whatever the skills and abilities say. */
        const val CHAIN_LIMIT = 8

        const val STEADY_LUCK = 0.10
        const val PULL_LUCK = 0.15
        const val PULL_RADIUS = 0.25f
        const val FIZZ_CHANCE = 0.3f
        const val FIZZ_LUCK = 0.1
        const val FIZZ_DELAY = 0.12f
        const val ROLL_CHANCE = 0.5f
        const val ROLL_MIN = 0.12f
        const val ROLL_EXTRA = 0.18f
        const val ROLL_SECONDS = 0.8f
        const val ROLL_HIT = 0.004f
        const val GUSH_CHANCE = 0.25f
        const val GUSH_RADIUS = 0.16f
        const val CORK_CHANCE = 0.35f
        const val CORK_SECONDS = 0.55f
        const val CORK_MIN_DISTANCE = 0.15f
        const val CORK_LUCK = 0.3
        const val CORK_PAYS = 2.0
        const val ENTANGLE_CHANCE = 0.5f
        const val ENTANGLE_DELAY = 0.15f

        const val BALL_RADIUS = 0.06f
        const val BALL_REACH = 0.035f
        const val LANE_HALF_WIDTH = 0.08f
        const val BOWL_LUCK = 0.25
        const val BOWL_PAYS = 4.0
    }
}
