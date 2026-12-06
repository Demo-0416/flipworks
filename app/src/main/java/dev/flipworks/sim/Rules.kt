package dev.flipworks.sim

import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sqrt

/** Every number the shop, upgrades and skill tree feed into, derived from a [Ledger]. */
object Rules {
    const val BASE_UPRIGHT = 0.35
    const val MAX_UPRIGHT = 0.90
    const val BASE_HEADSTAND = 0.01
    const val HEADSTAND_PAYS = 10.0
    const val GOLDEN_PAYS = 20.0
    const val DOUBLE_PAYS = 3.0

    const val RING_RADIUS = 0.11f
    const val PALM_RADIUS = 0.11f

    const val RECYCLER_COST = 1_000.0
    const val BOT_BASE_COST = 30.0
    const val BOT_GROWTH = 1.4
    const val BOT_BASE_MAX = 10
    const val BOTS_PER_LEVEL = 10
    const val BOT_INTERVAL = 2.4f
    const val BOT_RADIUS = 0.05f

    const val BASE_POP = 0.2
    const val COMBO_WINDOW = 1.6f
    const val COMBO_CAP = 25
    const val COMBO_STEP = 0.02
    const val BASE_CHARGES = 3

    /** Chance that a landing bottle knocks a resting neighbour into a hop of its own. */
    const val KNOCK_BASE = 0.3

    /** Each link further down a chain of knocks pays this much more. */
    const val KNOCK_BONUS = 0.25

    /** Run earnings needed before going public. */
    const val IPO_THRESHOLD = 1.0e10
    const val SHARE_BONUS = 0.05
    const val OFFLINE_BASE = 0.25
    const val OFFLINE_CAP_SECONDS = 8 * 3600.0

    fun Ledger.tierMultiplier(t: Tier): Double = 2.0.pow(level(Upgrade.income(t)))

    fun Ledger.globalMultiplier(): Double =
        (1.0 + SHARE_BONUS * shares) * 1.25.pow(level(Skill.BRAND)) * (1.0 + 0.15 * level(Skill.COLLECTION))

    fun Ledger.uprightChance(): Double =
        (BASE_UPRIGHT + 0.025 * level(Upgrade.LUCK) + 0.03 * level(Skill.STEADY)).coerceAtMost(MAX_UPRIGHT)

    fun Ledger.headstandChance(): Double = BASE_HEADSTAND + 0.01 * level(Skill.HEADSTAND)

    fun Ledger.doubleSpinChance(): Double = 0.08 * level(Skill.DOUBLE_SPIN)

    fun Ledger.goldenChance(): Double = 0.008 * level(Skill.GOLDEN)

    fun Ledger.ringRadius(): Float = RING_RADIUS * (1f + 0.1f * level(Upgrade.RING)) * (1f + 0.1f * level(Skill.BIG_HAND))

    fun Ledger.palmRadius(): Float = PALM_RADIUS * (1f + 0.1f * level(Skill.BIG_HAND))

    fun Ledger.discount(): Double = 1.0 - 0.05 * level(Skill.WHOLESALE)

    fun Ledger.tierCost(t: Tier): Double = t.cost(owned(t), discount())

    fun Ledger.botCost(): Double = BOT_BASE_COST * BOT_GROWTH.pow(bots)

    fun Ledger.botMax(): Int = BOT_BASE_MAX + BOTS_PER_LEVEL * level(Skill.MORE_BOTS)

    /** The most helpers a fully grown team can have. */
    val BOT_LIMIT: Int
        get() = BOT_BASE_MAX + BOTS_PER_LEVEL * Skill.MORE_BOTS.max

    fun Ledger.botInterval(): Float = BOT_INTERVAL * 0.9f.pow(level(Upgrade.BOT_SPEED))

    fun Ledger.botRadius(): Float = BOT_RADIUS * (1f + 0.3f * level(Skill.BOT_REACH))

    fun Ledger.popChance(): Double = BASE_POP + 0.1 * level(Skill.POP)

    fun Ledger.capsPerPop(t: Tier): Double = t.caps * (1.0 + 0.25 * level(Upgrade.RECYCLER)) * 1.5.pow(level(Skill.REFINE))

    fun Ledger.comboWindow(): Float = COMBO_WINDOW + 0.4f * level(Skill.RHYTHM)

    fun Ledger.comboCap(): Int = COMBO_CAP + 25 * level(Skill.STREAK)

    fun Ledger.comboMultiplier(combo: Int): Double = 1.0 + COMBO_STEP * combo.coerceAtMost(comboCap())

    fun Ledger.knockChance(): Double = KNOCK_BASE + 0.1 * level(Skill.KNOCK)

    /** How many links a chain of knocks may run before it stops. */
    fun Ledger.maxChain(): Int = 2 + level(Skill.KNOCK)

    fun Ledger.maxCharges(): Int = BASE_CHARGES + level(Skill.CHARGE)

    fun Ledger.rechargeSeconds(a: Ability): Float = a.recharge * (1f - 0.15f * level(Skill.QUICK))

    /** Strength of every ability effect: counts, durations and multipliers. */
    fun Ledger.power(): Float = 1f + 0.25f * level(Skill.AMPLIFY)

    fun Ledger.offlineFactor(): Double = OFFLINE_BASE + 0.25 * level(Skill.NIGHT_SHIFT)

    fun Ledger.ipoReady(): Boolean = runEarned >= IPO_THRESHOLD

    /** Shares granted for going public now: grows with the square root of what this run earned. */
    fun Ledger.ipoShares(): Int = floor(sqrt(runEarned / 1.0e8) * (1.0 + 0.2 * level(Skill.IPO_PREP))).toInt()

    /** Abilities unlock in order; each one is offered once the one before it is owned. */
    fun Ledger.abilityAvailable(a: Ability): Boolean = a.ordinal == 0 || unlocked(Ability.entries[a.ordinal - 1])

    fun Ledger.skillAvailable(s: Skill): Boolean = recycler && (s.requires == null || level(s.requires) > 0)

    fun Ledger.upgradeAvailable(u: Upgrade): Boolean =
        when {
            u.tier != null -> owned(u.tier) > 0
            u == Upgrade.RECYCLER -> recycler
            u == Upgrade.BOT_SPEED -> bots > 0
            else -> true
        }
}
