package dev.flipworks.sim

import dev.flipworks.sim.Rules.abilityAvailable
import dev.flipworks.sim.Rules.botCost
import dev.flipworks.sim.Rules.botMax
import dev.flipworks.sim.Rules.skillAvailable
import dev.flipworks.sim.Rules.tierCost
import dev.flipworks.sim.Rules.upgradeAvailable
import kotlin.random.Random

/**
 * A stand-in player: for [activeShare] of every ten seconds it jabs the ring at a bottle a few
 * times a second, casts whatever is charged and buys the cheapest thing it can afford. The balance
 * test measures the pacing with it, and debug builds can hand it the table.
 */
class Autoplayer(private val shop: Workshop, private val activeShare: Float = 0.6f, private val random: Random = Random(3)) {
    private var t = 0f
    private var shopTimer = 0f
    private var aimTimer = 0f

    fun update(dt: Float) {
        t += dt
        shop.pressed = (t % CYCLE) / CYCLE < activeShare
        aimTimer -= dt
        if (aimTimer <= 0f) {
            aimTimer = AIM_SECONDS
            val bottles = shop.bottles
            if (bottles.isNotEmpty()) {
                val b = bottles[random.nextInt(bottles.size)]
                shop.ringAt = Vec3(b.x, 0f, b.z)
            }
        }
        shopTimer -= dt
        if (shopTimer <= 0f) {
            shopTimer = 1f
            spend()
            for (a in Ability.entries) shop.cast(a)
        }
    }

    /**
     * Buys cheapest-first until nothing is affordable, except that it saves up for anything new
     * (a first bottle of a tier, the first bot, the recycler, an ability) it could afford within a
     * minute and a half, the way players chase the next unlock. Returns how many things it bought.
     */
    fun spend(): Int {
        var bought = 0
        while (bought < 50) {
            val options = moneyOptions()
            val l = shop.ledger
            val goal = options.filter { it.novel && it.cost <= maxOf(l.money, shop.incomeRate * 90.0) }.minByOrNull { it.cost }
            val pick =
                if (goal != null && goal.cost <= l.money) goal
                else options.filter { it.cost <= l.money && (goal == null || it.cost <= goal.cost * 0.1) }.minByOrNull { it.cost }
            if (pick == null || !pick.buy()) break
            bought++
        }
        while (bought < 100) {
            val skill = Skill.entries.filter { it != Skill.ROOT && shop.ledger.skillAvailable(it) && shop.ledger.level(it) < it.max }.minByOrNull { it.cost(shop.ledger.level(it)) } ?: break
            if (!shop.buySkill(skill)) break
            bought++
        }
        return bought
    }

    private class Option(val cost: Double, val novel: Boolean, val buy: () -> Boolean)

    private fun moneyOptions(): List<Option> {
        val l = shop.ledger
        val options = ArrayList<Option>()
        for (tier in Tier.entries) if (l.visible(tier) && l.owned(tier) < tier.max) options += Option(l.tierCost(tier), l.owned(tier) == 0) { shop.buyTier(tier) }
        if (l.bots < l.botMax()) options += Option(l.botCost(), l.bots == 0) { shop.buyBot() }
        if (!l.recycler) options += Option(Rules.RECYCLER_COST, true) { shop.buyRecycler() }
        for (u in Upgrade.entries) if (l.upgradeAvailable(u) && l.level(u) < u.max) options += Option(u.cost(l.level(u)), false) { shop.buyUpgrade(u) }
        for (a in Ability.entries) if (!l.unlocked(a) && l.abilityAvailable(a)) options += Option(a.unlockCost, true) { shop.unlockAbility(a) }
        return options
    }

    companion object {
        private const val CYCLE = 10f
        private const val AIM_SECONDS = 0.35f
    }
}
