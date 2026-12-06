package dev.flipworks.sim

import dev.flipworks.sim.Rules.botMax
import dev.flipworks.sim.Rules.ipoShares
import dev.flipworks.sim.Rules.maxChain
import dev.flipworks.sim.Rules.maxCharges
import dev.flipworks.sim.Rules.uprightChance
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkshopTest {
    // Abilities cast themselves by default; tests about something else cast by hand.
    private fun workshop(ledger: Ledger = Ledger(), autoCast: Boolean = false) = Workshop(ledger.also { it.autoCast = autoCast }, Random(7))

    private fun Workshop.settle(seconds: Float = 1f) {
        var t = 0f
        while (t < seconds) {
            update(1f / 60f)
            t += 1f / 60f
        }
    }

    private fun Workshop.landOnce(b: Bottle, pose: Pose, source: Source = Source.BOT): Event.Landed {
        events.clear()
        b.cooldown = 0f
        flip(b, source, forced = pose)
        repeat(120) {
            update(1f / 60f)
            events.filterIsInstance<Event.Landed>().firstOrNull { it.bottle === b }?.let { return it }
        }
        error("bottle never landed")
    }

    @Test
    fun aNewGameStartsWithOneWaterBottleAndNothingElse() {
        val w = workshop()
        assertEquals(1, w.bottles.size)
        assertEquals(Tier.WATER, w.bottles[0].tier)
        assertEquals(0.0, w.ledger.money, 0.0)
        assertEquals(0, w.bots.size)
    }

    @Test
    fun uprightLandingsPayTierValueTimesTheMultipliers() {
        val w = workshop()
        val b = w.bottles[0]
        assertEquals(1.0, w.landOnce(b, Pose.UPRIGHT).payout, 1e-9)
        w.ledger.upgrades[Upgrade.INCOME_WATER.ordinal] = 2
        assertEquals(4.0, w.landOnce(b, Pose.UPRIGHT).payout, 1e-9)
        assertEquals(40.0, w.landOnce(b, Pose.HEADSTAND).payout, 1e-9)
        assertEquals(0.0, w.landOnce(b, Pose.SIDE).payout, 0.0)
        w.ledger.shares = 10
        w.ledger.skills[Skill.BRAND.ordinal] = 1
        // 4 × (1 + 0.05·10) × 1.25
        assertEquals(7.5, w.landOnce(b, Pose.UPRIGHT).payout, 1e-9)
        assertEquals(4.0 + 40.0 + 7.5 + 1.0, w.ledger.money, 1e-9)
    }

    @Test
    fun onlyTheHandBuildsACombo() {
        val w = workshop()
        val b = w.bottles[0]
        w.landOnce(b, Pose.UPRIGHT, Source.BOT)
        assertEquals(0, w.combo)
        assertEquals(1.02, w.landOnce(b, Pose.UPRIGHT, Source.HAND).payout, 1e-9)
        assertEquals(1.04, w.landOnce(b, Pose.UPRIGHT, Source.HAND).payout, 1e-9)
        assertEquals(2, w.combo)
        w.settle(Rules.COMBO_WINDOW + 0.1f)
        assertEquals(0, w.combo)
        assertEquals(2, w.ledger.bestCombo)
    }

    @Test
    fun theRingFlipsEveryRestingBottleInsideIt() {
        val w = workshop()
        val b = w.bottles[0]
        w.ringAt = Vec3(b.x + 0.5f, 0f, b.z)
        w.pressed = true
        w.update(0.01f)
        assertFalse(b.airborne)
        w.ringAt = Vec3(b.x + 0.03f, 0f, b.z)
        w.update(0.01f)
        assertTrue(b.airborne)
        assertEquals(1L, w.ledger.flips)
    }

    @Test
    fun shopPricesGrowAndRespectLimits() {
        val w = workshop()
        w.ledger.money = 1_000.0
        assertTrue(w.buyTier(Tier.WATER))
        assertEquals(1_000.0 - 4.0 * 1.13, w.ledger.money, 1e-9)
        assertEquals(2, w.ledger.owned(Tier.WATER))
        assertEquals(2, w.bottles.size)
        assertFalse("a tier is hidden until the one before it is owned", w.buyTier(Tier.JUICE))
        w.ledger.money = 1e9
        w.ledger.owned[Tier.WATER.ordinal] = Tier.WATER.max
        assertFalse(w.buyTier(Tier.WATER))
        repeat(Rules.BOT_BASE_MAX) { assertTrue(w.buyBot()) }
        assertFalse("bot cap", w.buyBot())
        assertEquals(10, w.ledger.botMax())
        assertFalse("bot speed needs bots", Workshop(Ledger(), Random(1)).buyUpgrade(Upgrade.BOT_SPEED))
    }

    @Test
    fun theSkillTreeNeedsTheRecyclerAndEachParent() {
        val w = workshop()
        w.ledger.caps = 1e6
        assertFalse(w.buySkill(Skill.STEADY))
        w.ledger.money = Rules.RECYCLER_COST
        assertTrue(w.buyRecycler())
        assertEquals(1, w.ledger.level(Skill.ROOT))
        assertFalse("needs steady first", w.buySkill(Skill.HEADSTAND))
        assertTrue(w.buySkill(Skill.STEADY))
        assertEquals(1e6 - Skill.STEADY.baseCost, w.ledger.caps, 1e-9)
        assertTrue(w.buySkill(Skill.HEADSTAND))
        repeat(4) { assertTrue(w.buySkill(Skill.STEADY)) }
        assertFalse("steady is capped at 5", w.buySkill(Skill.STEADY))
        assertEquals(Rules.BASE_UPRIGHT + 0.15, w.ledger.uprightChance(), 1e-9)
    }

    @Test
    fun abilitiesSpendChargesAndRecharge() {
        val w = workshop()
        w.ledger.money = 1e5
        assertFalse("bowling needs the slam first", w.unlockAbility(Ability.BOWLING))
        assertTrue(w.unlockAbility(Ability.SLAM))
        assertEquals(3, w.ledger.charges[Ability.SLAM.ordinal])
        assertTrue(w.cast(Ability.SLAM))
        assertTrue(w.bottles.all { it.airborne })
        assertEquals(2, w.ledger.charges[Ability.SLAM.ordinal])
        w.settle(Ability.SLAM.recharge + 0.1f)
        assertEquals(3, w.ledger.charges[Ability.SLAM.ordinal])
    }

    @Test
    fun abilitiesCastThemselvesOnceFullWithoutAnySkill() {
        val ledger = Ledger().apply {
            owned[Tier.WATER.ordinal] = 10
            abilities[Ability.SLAM.ordinal] = true
        }
        val full = ledger.maxCharges()
        ledger.charges[Ability.SLAM.ordinal] = full
        val w = workshop(ledger, autoCast = true)
        w.settle(0.1f)
        assertEquals(1L, w.ledger.casts)
        assertEquals("one charge spent, the rest kept for the player", full - 1, w.ledger.charges[Ability.SLAM.ordinal])
    }

    @Test
    fun aCastReportsWhatItsBottlesEarnedOnceTheLastLands() {
        val ledger = Ledger().apply {
            owned[Tier.WATER.ordinal] = 12
            abilities[Ability.SLAM.ordinal] = true
            charges[Ability.SLAM.ordinal] = 1
        }
        val w = workshop(ledger)
        w.settle(1f)
        w.events.clear()
        assertTrue(w.cast(Ability.SLAM))
        var payoff: Event.Payoff? = null
        var paid = 0.0
        var steps = 0
        while (payoff == null && steps++ < 1200) {
            w.update(1f / 60f)
            for (e in w.events) {
                if (e is Event.Landed && e.bottle.ability == Ability.SLAM) paid += e.payout
                if (e is Event.Payoff) payoff = e
            }
            w.events.clear()
        }
        val report = payoff ?: error("no payoff reported")
        assertEquals(Ability.SLAM, report.ability)
        assertTrue("earned ${report.earned}", report.earned > 0.0)
        assertEquals(paid, report.earned, 1e-9)
        assertEquals(report.earned, w.ledger.abilityEarned, 1e-9)
        assertTrue("reported only after the last of its bottles landed", w.bottles.none { it.airborne && it.ability == Ability.SLAM })
        assertEquals(report.earned, w.lastPayoff[Ability.SLAM.ordinal], 1e-9)
    }

    @Test
    fun aRallySendsEveryRestingHelperOutWhenAnAbilityIsCast() {
        val ledger = Ledger().apply {
            owned[Tier.WATER.ordinal] = 10
            bots = 4
            skills[Skill.RALLY.ordinal] = 1
            abilities[Ability.SLAM.ordinal] = true
            charges[Ability.SLAM.ordinal] = 1
        }
        val w = workshop(ledger)
        for (bot in w.bots) bot.cooldown = 5f
        assertTrue(w.cast(Ability.SLAM))
        assertTrue(w.bots.all { it.cooldown == 0f })
    }

    @Test
    fun theBowlingBallSendsItsRowFlyingAndLeaves() {
        val ledger = Ledger().apply {
            owned[Tier.WATER.ordinal] = 20
            Ability.entries.take(2).forEach {
                abilities[it.ordinal] = true
                charges[it.ordinal] = 3
            }
        }
        val w = workshop(ledger)
        w.settle(1f)
        assertTrue(w.cast(Ability.BOWLING))
        var struck = 0
        repeat((Ability.BOWLING.duration * 60).toInt()) {
            w.events.clear()
            w.update(1f / 60f)
            struck += w.events.filterIsInstance<Event.Strike>().sumOf { it.count }
        }
        assertTrue("struck $struck", struck >= 3)
        w.settle(3f)
        assertEquals(null, w.ball)
        assertTrue(w.bottles.none { it.airborne })
        assertTrue(w.ledger.money > 0.0)
        assertTrue(w.ledger.has(Achievement.BOWLING))
    }

    /** Flips [b] onto a forced pose and moves [neighbour] next to where it will come down. */
    private fun Workshop.landBeside(b: Bottle, neighbour: Bottle, pose: Pose, chain: Int) {
        b.cooldown = 0f
        flip(b, Source.BOT, forced = pose, chain = chain)
        val to = (b.motion as Flight).to
        neighbour.x = to.x + 0.02f
        neighbour.z = to.z
        neighbour.cooldown = 0f
        events.clear()
        repeat(120) {
            update(1f / 60f)
            if (events.any { it is Event.Landed && it.bottle === b }) return
        }
        error("bottle never landed")
    }

    @Test
    fun aLandingKnocksALightNeighbourOneLinkDownTheChain() {
        val w = workshop(Ledger().apply { owned[Tier.WATER.ordinal] = 2 })
        w.settle(1f)
        val (b, o) = w.bottles
        w.landBeside(b, o, Pose.UPRIGHT, chain = 0)
        assertTrue("water is always knocked", o.airborne)
        assertEquals(1, o.chain)
        assertTrue(w.events.any { it is Event.Knocked && it.bottle === o && it.chain == 1 })
    }

    @Test
    fun aChainStopsAtItsLimitAndLeavesBottlesApart() {
        val w = workshop(Ledger().apply { owned[Tier.WATER.ordinal] = 2 })
        w.settle(1f)
        val (b, o) = w.bottles
        w.landBeside(b, o, Pose.UPRIGHT, chain = w.ledger.maxChain())
        assertFalse(o.airborne)
        assertTrue(Footprint.gap(b, o, FloatArray(2)) >= 0f)
    }

    @Test
    fun aBottleFallingOverIsSlidOffTheOneItsNeckLandsOn() {
        val w = workshop(Ledger().apply { owned[Tier.WATER.ordinal] = 2 })
        w.settle(1f)
        val (b, o) = w.bottles
        // Far enough from the center to miss it, near enough for the lying neck to cover it.
        b.cooldown = 0f
        w.flip(b, Source.BOT, forced = Pose.SIDE, chain = w.ledger.maxChain())
        val flight = b.motion as Flight
        o.x = flight.to.x + kotlin.math.sin(flight.yawTo) * 0.08f
        o.z = flight.to.z + kotlin.math.cos(flight.yawTo) * 0.08f
        assertTrue("centers clear of each other", 0.08f > 2 * BottleSize.RADIUS)
        w.settle(2f)
        assertTrue(w.bottles.none { it.airborne })
        assertTrue("gap ${Footprint.gap(b, o, FloatArray(2))}", Footprint.gap(b, o, FloatArray(2)) >= 0f)
    }

    @Test
    fun footprintsMeasureTheClearanceBetweenDiscsAndCapsules() {
        val away = FloatArray(2)
        fun bottle(x: Float, z: Float, yaw: Float, pose: Pose) = Bottle(0, Tier.WATER, x, z, yaw, pose)
        val r2 = 2 * BottleSize.RADIUS
        val half = BottleSize.HEIGHT / 2f - BottleSize.RADIUS
        // Two standing bottles: center distance less both radii.
        assertEquals(0.1f - r2, Footprint.gap(bottle(0.1f, 0f, 0f, Pose.UPRIGHT), bottle(0f, 0f, 0f, Pose.UPRIGHT), away), 1e-5f)
        assertEquals(1f, away[0], 1e-5f)
        // Two lying bottles end to end along +Z (yaw 0 points the axis along Z).
        assertEquals(0.2f - 2 * half - r2, Footprint.gap(bottle(0f, 0.2f, 0f, Pose.SIDE), bottle(0f, 0f, 0f, Pose.SIDE), away), 1e-5f)
        // Side by side, parallel: only the radii count.
        assertEquals(0.06f - r2, Footprint.gap(bottle(0.06f, 0.01f, 0f, Pose.SIDE), bottle(0f, 0f, 0f, Pose.SIDE), away), 1e-5f)
        // A standing bottle off the end of a lying one's neck, then crossing it.
        assertEquals(0.1f - half - r2, Footprint.gap(bottle(0f, 0.1f, 0f, Pose.UPRIGHT), bottle(0f, 0f, 0f, Pose.SIDE), away), 1e-5f)
        assertTrue(Footprint.gap(bottle(0.02f, 0.03f, 0f, Pose.UPRIGHT), bottle(0f, 0f, 0f, Pose.SIDE), away) < 0f)
        // Crossed lying bottles overlap where they cross.
        assertEquals(-r2, Footprint.gap(bottle(0f, 0f, (Math.PI / 2).toFloat(), Pose.SIDE), bottle(0f, 0f, 0f, Pose.SIDE), away), 1e-5f)
    }

    @Test
    fun goldenRainPaysAndClearsItself() {
        val ledger = Ledger().apply {
            Ability.entries.take(4).forEach {
                abilities[it.ordinal] = true
                charges[it.ordinal] = 3
            }
        }
        val w = workshop(ledger)
        assertTrue(w.cast(Ability.RAIN))
        w.settle(Ability.RAIN.duration + 3f)
        assertEquals(1, w.bottles.size)
        assertTrue(w.ledger.money >= 20 * Workshop.RAIN_PAYS)
    }

    @Test
    fun capsRefillAbilityCharges() {
        val ledger = Ledger().apply {
            abilities[Ability.BOWLING.ordinal] = true
            charges[Ability.BOWLING.ordinal] = 3
            caps = 2_000.0
        }
        val w = workshop(ledger)
        assertFalse("already full", w.refill(Ability.BOWLING))
        ledger.charges[Ability.BOWLING.ordinal] = 0
        assertTrue(w.refill(Ability.BOWLING))
        assertEquals(3, ledger.charges[Ability.BOWLING.ordinal])
        assertEquals(2_000.0 - 1_200.0, ledger.caps, 1e-9)
    }

    @Test
    fun goingPublicTradesTheRunForShares() {
        val ledger = Ledger().apply {
            runEarned = 4e10
            money = 5e11
            caps = 123.0
            recycler = true
            bots = 12
            botRate = 5e6
            owned[Tier.COLA.ordinal] = 3
            upgrades[Upgrade.LUCK.ordinal] = 4
            skills[Skill.STEADY.ordinal] = 2
            abilities[Ability.SLAM.ordinal] = true
        }
        val w = workshop(ledger)
        assertEquals(20, ledger.ipoShares())
        assertTrue(w.goPublic())
        assertEquals(20, ledger.shares)
        assertEquals(0.0, ledger.money, 0.0)
        assertEquals(1, ledger.totalBottles)
        assertEquals(1, w.bottles.size)
        assertEquals(0, w.bots.size)
        assertEquals(0, ledger.level(Upgrade.LUCK))
        assertEquals(2, ledger.level(Skill.STEADY))
        assertEquals(123.0, ledger.caps, 0.0)
        assertTrue(ledger.recycler)
        assertTrue(ledger.unlocked(Ability.SLAM))
        assertEquals("the old run's bots no longer earn offline", 0.0, ledger.botRate, 0.0)
        assertEquals(0.0, w.incomeRate, 0.0)
        assertFalse("not again until the next run earns enough", w.goPublic())
    }

    @Test
    fun offlineEarningsComeFromBotsAndAreCapped() {
        val ledger = Ledger().apply {
            bots = 5
            botRate = 100.0
            savedAt = 1_000_000L
        }
        val w = workshop(ledger)
        assertEquals(100.0 * 3600 * Rules.OFFLINE_BASE, w.payOffline(1_000_000L + 3_600_000L), 1e-6)
        assertEquals(100.0 * Rules.OFFLINE_CAP_SECONDS * Rules.OFFLINE_BASE, Workshop(Ledger.decode(ledger.encode()), Random(1)).payOffline(1_000_000L + 100L * 3_600_000L), 1e-6)
    }

    @Test
    fun theLedgerSurvivesARoundTrip() {
        val l = Ledger().apply {
            money = 1.5e13
            caps = 4321.5
            shares = 7
            owned[Tier.GRAPE.ordinal] = 4
            bots = 33
            upgrades[Upgrade.RING.ordinal] = 6
            skills[Skill.RALLY.ordinal] = 1
            abilityEarned = 2.5e9
            recycler = true
            abilities[Ability.WHIRL.ordinal] = true
            charges[Ability.WHIRL.ordinal] = 2
            achievements[Achievement.GOLDEN.ordinal] = true
            flips = 123_456_789L
            bestCombo = 61
            playSeconds = 3600.5
            savedAt = 1_765_000_000_000L
            music = false
            tableRaise = -6
        }
        val r = Ledger.decode(l.encode())
        assertEquals(l.encode(), r.encode())
        assertEquals(1.5e13, r.money, 0.0)
        assertEquals(4, r.owned(Tier.GRAPE))
        assertFalse(r.music)
        assertEquals(-6, r.tableRaise)
        val over = r.startedOver()
        assertEquals("starting over keeps settings", -6, over.tableRaise)
        assertEquals(0.0, over.money, 0.0)
        val fresh = Ledger.decode("money=12\nunknown=3\nowned=0,2\n")
        assertEquals(12.0, fresh.money, 0.0)
        assertEquals("water is never sold out to zero", 1, fresh.owned(Tier.WATER))
        assertEquals(2, fresh.owned(Tier.SODA))
    }

    @Test
    fun rolledLandingsFollowTheOdds() {
        val ledger = Ledger().apply { owned[Tier.WATER.ordinal] = 25 }
        val w = workshop(ledger)
        var landed = 0
        var up = 0
        repeat(400) {
            w.events.clear()
            for (b in w.bottles) {
                b.cooldown = 0f
                w.flip(b, Source.BOT)
            }
            w.settle(1f)
            for (e in w.events) if (e is Event.Landed) {
                landed++
                if (e.pose != Pose.SIDE) up++
            }
        }
        val share = up / landed.toDouble()
        assertEquals(Rules.BASE_UPRIGHT + Rules.BASE_HEADSTAND, share, 0.02)
    }
}
