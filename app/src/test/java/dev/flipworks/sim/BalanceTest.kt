package dev.flipworks.sim

import kotlin.random.Random
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plays a whole run with the [Autoplayer] and checks the pacing a first-time player would feel.
 * A silent change to prices or payouts shows up here as a milestone drifting out of its window.
 */
class BalanceTest {
    @Test
    fun aRunPacesLikeAnAfternoon() {
        // One run's early milestones swing by minutes on its luck, so the pacing is judged on the
        // median of a few.
        val runs = SEEDS.map { play(it) }
        fun at(name: String) = runs.map { it[name] ?: Double.POSITIVE_INFINITY }.sorted()[runs.size / 2]
        assertTrue("first bot ${at("first bot")}", at("first bot") in 0.5..4.0)
        assertTrue("soda ${at("SODA")}", at("SODA") in 1.0..8.0)
        assertTrue("recycler ${at("recycler")}", at("recycler") in 4.0..20.0)
        assertTrue("bowling ${at("BOWLING")}", at("BOWLING") in 15.0..50.0)
        assertTrue("cola ${at("COLA")}", at("COLA") in 30.0..80.0)
        assertTrue("quantum ${at("QUANTUM")}", at("QUANTUM") in 90.0..170.0)
        assertTrue("ipo ${at("ipo ready")}", at("ipo ready") in 90.0..180.0)
        assertTrue("skill tree ${at("skill tree")}", at("skill tree") in 90.0..220.0)
        assertTrue("collector ${at("collector")}", at("collector") in 110.0..220.0)
    }

    private fun play(seed: Int): Map<String, Double> {
        val w = Workshop(Ledger(), Random(seed))
        val player = Autoplayer(w)
        val reached = LinkedHashMap<String, Double>()
        fun mark(name: String, done: Boolean) {
            if (done && name !in reached) reached[name] = w.time / 60.0
        }
        val dt = 1f / 20f
        var nextLog = 0.0
        while (w.time < 5 * 3600.0) {
            if (w.time >= nextLog) {
                nextLog += 900.0
                println("seed=$seed t=${(w.time / 60).toInt()}m money=${Num.short(w.ledger.money)} rate=${Num.short(w.incomeRate)}/s caps=${Num.short(w.ledger.caps)} bots=${w.ledger.bots} bottles=${w.ledger.totalBottles} skills=${w.ledger.skillLevels} flips=${w.ledger.flips} abilities=${(100 * w.ledger.abilityEarned / w.ledger.totalEarned.coerceAtLeast(1.0)).toInt()}%")
            }
            player.update(dt)
            w.update(dt)
            w.events.clear()
            val l = w.ledger
            mark("first bot", l.bots > 0)
            mark("recycler", l.recycler)
            for (t in Tier.entries) mark(t.name, l.owned(t) > 0)
            for (a in Ability.entries) mark(a.name, l.unlocked(a))
            mark("25 bots", l.bots >= 25)
            mark("ipo ready", l.runEarned >= Rules.IPO_THRESHOLD)
            mark("skill tree", l.skillLevels >= Skill.totalLevels)
            mark("collector", Tier.entries.all { l.owned(it) >= it.max })
            if ("collector" in reached && "skill tree" in reached && "ipo ready" in reached) break
        }
        println("seed=$seed milestones (minutes): " + reached.entries.joinToString { "${it.key}=${"%.1f".format(it.value)}" })
        return reached
    }

    private companion object {
        val SEEDS = listOf(42, 7, 2026)
    }
}
