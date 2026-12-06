package dev.flipworks.sim

/**
 * Everything that survives a restart: currencies, purchases, the skill tree, records and settings.
 * Bottles on the table are not saved; they are laid out again from [owned] on load.
 */
class Ledger {
    var money = 0.0
    var caps = 0.0
    var shares = 0
    val owned = IntArray(Tier.entries.size).also { it[Tier.WATER.ordinal] = 1 }
    var bots = 0
    val upgrades = IntArray(Upgrade.entries.size)
    val skills = IntArray(Skill.entries.size)
    var recycler = false
    val abilities = BooleanArray(Ability.entries.size)
    val charges = IntArray(Ability.entries.size)
    val achievements = BooleanArray(Achievement.entries.size)

    var flips = 0L
    var uprights = 0L
    var headstands = 0L
    var goldens = 0L
    var bestCombo = 0
    var totalEarned = 0.0
    var runEarned = 0.0
    var capsEarned = 0.0
    var playSeconds = 0.0
    var ipos = 0
    var casts = 0L

    /** Everything abilities have earned, the knocks and hops they set off included. */
    var abilityEarned = 0.0

    /** Recent helper income per second, the basis of offline earnings. */
    var botRate = 0.0

    /** Wall-clock milliseconds of the last save; 0 before the first. */
    var savedAt = 0L

    var autoCast = true
    var music = true
    var sound = true

    /** How far the player raised (or, negative, lowered) the table from where it stands by default, in cm. */
    var tableRaise = 0

    /** A fresh run that keeps the player's settings. */
    fun startedOver(): Ledger =
        Ledger().also {
            it.autoCast = autoCast
            it.music = music
            it.sound = sound
            it.tableRaise = tableRaise
        }

    fun owned(t: Tier) = owned[t.ordinal]

    fun level(u: Upgrade) = upgrades[u.ordinal]

    fun level(s: Skill) = skills[s.ordinal]

    fun unlocked(a: Ability) = abilities[a.ordinal]

    fun has(a: Achievement) = achievements[a.ordinal]

    /** A tier shows up in the shop once the one before it is on the table. */
    fun visible(t: Tier) = t == Tier.WATER || owned[t.ordinal - 1] > 0 || owned[t.ordinal] > 0

    val totalBottles: Int
        get() = owned.sum()

    val skillLevels: Int
        get() = skills.sum()

    fun encode(): String = buildString {
        fun put(key: String, value: Any) = append(key).append('=').append(value).append('\n')
        put("version", VERSION)
        put("money", money)
        put("caps", caps)
        put("shares", shares)
        put("owned", owned.joinToString(","))
        put("bots", bots)
        put("upgrades", upgrades.joinToString(","))
        put("skills", skills.joinToString(","))
        put("recycler", recycler)
        put("abilities", abilities.joinToString(","))
        put("charges", charges.joinToString(","))
        put("achievements", achievements.joinToString(","))
        put("flips", flips)
        put("uprights", uprights)
        put("headstands", headstands)
        put("goldens", goldens)
        put("bestCombo", bestCombo)
        put("totalEarned", totalEarned)
        put("abilityEarned", abilityEarned)
        put("runEarned", runEarned)
        put("capsEarned", capsEarned)
        put("playSeconds", playSeconds)
        put("ipos", ipos)
        put("casts", casts)
        put("botRate", botRate)
        put("savedAt", savedAt)
        put("autoCast", autoCast)
        put("music", music)
        put("sound", sound)
        put("tableRaise", tableRaise)
    }

    companion object {
        private const val VERSION = 1

        /**
         * Reads [text] written by [encode]. Unknown keys are ignored and missing ones keep their
         * defaults, so saves from older builds still load after enums grow.
         */
        fun decode(text: String): Ledger {
            val map = text.lineSequence().mapNotNull { line -> line.indexOf('=').takeIf { it > 0 }?.let { line.substring(0, it) to line.substring(it + 1) } }.toMap()
            val l = Ledger()
            fun d(key: String, set: (Double) -> Unit) = map[key]?.toDoubleOrNull()?.let(set)
            fun i(key: String, set: (Int) -> Unit) = map[key]?.toIntOrNull()?.let(set)
            fun g(key: String, set: (Long) -> Unit) = map[key]?.toLongOrNull()?.let(set)
            fun b(key: String, set: (Boolean) -> Unit) = map[key]?.toBooleanStrictOrNull()?.let(set)
            fun ints(key: String, into: IntArray) = map[key]?.split(',')?.forEachIndexed { k, v -> if (k < into.size) v.toIntOrNull()?.let { into[k] = it } }
            fun bools(key: String, into: BooleanArray) = map[key]?.split(',')?.forEachIndexed { k, v -> if (k < into.size) v.toBooleanStrictOrNull()?.let { into[k] = it } }
            d("money") { l.money = it }
            d("caps") { l.caps = it }
            i("shares") { l.shares = it }
            ints("owned", l.owned)
            i("bots") { l.bots = it }
            ints("upgrades", l.upgrades)
            ints("skills", l.skills)
            b("recycler") { l.recycler = it }
            bools("abilities", l.abilities)
            ints("charges", l.charges)
            bools("achievements", l.achievements)
            g("flips") { l.flips = it }
            g("uprights") { l.uprights = it }
            g("headstands") { l.headstands = it }
            g("goldens") { l.goldens = it }
            i("bestCombo") { l.bestCombo = it }
            d("totalEarned") { l.totalEarned = it }
            d("abilityEarned") { l.abilityEarned = it }
            d("runEarned") { l.runEarned = it }
            d("capsEarned") { l.capsEarned = it }
            d("playSeconds") { l.playSeconds = it }
            i("ipos") { l.ipos = it }
            g("casts") { l.casts = it }
            d("botRate") { l.botRate = it }
            g("savedAt") { l.savedAt = it }
            b("autoCast") { l.autoCast = it }
            b("music") { l.music = it }
            b("sound") { l.sound = it }
            i("tableRaise") { l.tableRaise = it }
            if (l.owned[Tier.WATER.ordinal] < 1) l.owned[Tier.WATER.ordinal] = 1
            return l
        }
    }
}
