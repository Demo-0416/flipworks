package dev.flipworks.sim

import kotlin.math.pow

/**
 * The bottles, cheapest first. A landing upright pays [value]; [caps] is what its cap is worth to
 * the recycler. Each purchase of a tier costs [growth] times the last one, up to [max] on the table.
 */
enum class Tier(
    val zh: String,
    val trait: Trait,
    val baseCost: Double,
    val growth: Double,
    val max: Int,
    val value: Double,
    val caps: Double,
) {
    WATER("矿泉水", Trait.LIGHT, 4.0, 1.13, 25, 1.0, 1.0),
    SODA("青柠汽水", Trait.FIZZ, 100.0, 1.14, 20, 6.0, 2.0),
    JUICE("鲜橙汁", Trait.STEADY, 2.5e3, 1.15, 20, 36.0, 3.0),
    GRAPE("葡萄气泡水", Trait.ROLL, 5.0e4, 1.16, 18, 220.0, 5.0),
    COLA("可乐", Trait.GUSH, 1.0e6, 1.17, 15, 1.3e3, 8.0),
    CHAMPAGNE("香槟", Trait.CORK, 2.0e7, 1.19, 12, 8.0e3, 13.0),
    NEBULA("星云瓶", Trait.PULL, 4.0e8, 1.22, 8, 5.0e4, 21.0),
    QUANTUM("量子瓶", Trait.ENTANGLE, 8.0e9, 1.3, 5, 3.0e5, 34.0);

    fun cost(owned: Int, discount: Double = 1.0) = baseCost * growth.pow(owned) * discount

    val next: Tier?
        get() = entries.getOrNull(ordinal + 1)
}

/** What each kind of bottle does besides paying: how it reacts to knocks and what its landings set off. */
enum class Trait(val zh: String, val desc: String) {
    LIGHT("轻巧", "被别的瓶子撞到，一定会弹起来"),
    FIZZ("气泡", "立住后有 30% 几率冒泡，自己再弹一次"),
    STEADY("沉稳", "重心低，立住率 +10%"),
    ROLL("圆滚滚", "侧躺落地时有一半几率滚出去，撞翻沿途的瓶子"),
    GUSH("喷涌", "立住时有 25% 几率喷出一圈汽水，周围的瓶子全部弹起"),
    CORK("开香槟", "立住时有 35% 几率崩出瓶塞，砸翻远处一个瓶子，那一下收益 ×2"),
    PULL("引力", "身边 25 厘米内的瓶子，立住率 +15%"),
    ENTANGLE("纠缠", "立住时有一半几率，让另一个瓶子翻出和它一样的结果"),
}

/** Money upgrades. Income upgrades double one tier's payout per level. */
enum class Upgrade(val zh: String, val desc: String, val baseCost: Double, val growth: Double, val max: Int, val tier: Tier? = null) {
    INCOME_WATER("矿泉水收益", "矿泉水的收益 ×2", 30.0, 3.2, 8, Tier.WATER),
    INCOME_SODA("青柠汽水收益", "青柠汽水的收益 ×2", 700.0, 3.2, 8, Tier.SODA),
    INCOME_JUICE("鲜橙汁收益", "鲜橙汁的收益 ×2", 1.6e4, 3.2, 8, Tier.JUICE),
    INCOME_GRAPE("葡萄气泡水收益", "葡萄气泡水的收益 ×2", 3.2e5, 3.2, 8, Tier.GRAPE),
    INCOME_COLA("可乐收益", "可乐的收益 ×2", 6.4e6, 3.2, 8, Tier.COLA),
    INCOME_CHAMPAGNE("香槟收益", "香槟的收益 ×2", 1.3e8, 3.2, 8, Tier.CHAMPAGNE),
    INCOME_NEBULA("星云瓶收益", "星云瓶的收益 ×2", 2.6e9, 3.2, 8, Tier.NEBULA),
    INCOME_QUANTUM("量子瓶收益", "量子瓶的收益 ×2", 5.2e10, 3.2, 8, Tier.QUANTUM),
    RING("翻瓶圈", "手里的翻瓶圈半径 +10%", 60.0, 2.6, 10),
    LUCK("手感", "立住的概率 +2.5%", 300.0, 3.0, 10),
    BOT_SPEED("帮手提速", "帮手出手间隔 -10%", 1.5e3, 2.8, 10),
    RECYCLER("回收效率", "每个瓶盖多回收 25%", 6.0e3, 3.2, 10);

    fun cost(level: Int) = baseCost * growth.pow(level)

    companion object {
        fun income(tier: Tier) = entries.first { it.tier == tier }
    }
}

/** Skill tree branches, laid out left to right under the recycler. */
enum class Branch(val zh: String) {
    LUCK("手感"),
    CAPS("瓶盖"),
    BOTS("帮手"),
    POWER("能力"),
    COMBO("连击"),
    CAPITAL("资本"),
}

/**
 * Skill tree nodes, bought with bottle caps. Every branch hangs off [ROOT] and each node needs
 * the one before it at level 1 or more.
 */
enum class Skill(
    val zh: String,
    val desc: String,
    val branch: Branch?,
    val requires: Skill?,
    val max: Int,
    val baseCost: Double,
    val growth: Double,
) {
    ROOT("瓶盖回收机", "把瓶盖变成技能点。买下回收机后自动点亮", null, null, 1, 0.0, 1.0),

    STEADY("稳手", "立住的概率 +3%", Branch.LUCK, ROOT, 5, 600.0, 2.2),
    HEADSTAND("倒立大师", "倒立（瓶盖着地，收益 ×10）的概率 +1%", Branch.LUCK, STEADY, 3, 3600.0, 2.5),
    DOUBLE_SPIN("双旋", "每次翻瓶有 8% 概率转两圈，立住收益 ×3", Branch.LUCK, HEADSTAND, 3, 15000.0, 2.6),
    GOLDEN("点石成金", "立住时 +0.8% 概率变成金瓶，收益 ×20", Branch.LUCK, DOUBLE_SPIN, 3, 90000.0, 3.0),

    POP("开盖手法", "立住时掉出瓶盖的概率 +10%", Branch.CAPS, ROOT, 5, 900.0, 2.2),
    REFINE("瓶盖精炼", "每个瓶盖 ×1.5", Branch.CAPS, POP, 5, 5400.0, 2.6),
    COLLECTION("瓶盖收藏", "所有收益 +15%", Branch.CAPS, REFINE, 5, 30000.0, 2.8),

    MORE_BOTS("扩编", "帮手上限 +10", Branch.BOTS, ROOT, 4, 1200.0, 3.0),
    BOT_REACH("大手掌", "帮手一次翻动的范围 +30%", Branch.BOTS, MORE_BOTS, 3, 7200.0, 2.8),
    BOT_TASTE("识货", "帮手专挑最值钱的瓶子翻", Branch.BOTS, BOT_REACH, 1, 36000.0, 1.0),
    NIGHT_SHIFT("夜班", "离线时帮手的收益 +25%", Branch.BOTS, BOT_TASTE, 3, 54000.0, 3.0),

    CHARGE("蓄能", "每个能力多存 1 次", Branch.POWER, ROOT, 2, 3000.0, 4.0),
    QUICK("快充", "能力充能时间 -15%", Branch.POWER, CHARGE, 3, 9000.0, 2.8),
    RALLY("号令", "施放能力时，所有歇着的帮手立刻出动翻瓶", Branch.POWER, QUICK, 1, 48000.0, 1.0),
    AMPLIFY("能力强化", "所有能力的效果 +25%", Branch.POWER, RALLY, 3, 150000.0, 3.0),

    RHYTHM("节奏感", "连击判定时间 +0.4 秒", Branch.COMBO, ROOT, 3, 720.0, 2.5),
    STREAK("连击上限", "连击上限 +25（每层连击收益 +2%）", Branch.COMBO, RHYTHM, 2, 6000.0, 4.0),
    BIG_HAND("大手", "翻瓶圈和徒手扫桌的范围 +10%", Branch.COMBO, STREAK, 3, 15000.0, 2.8),

    WHOLESALE("批发价", "买瓶子便宜 5%", Branch.CAPITAL, ROOT, 4, 1500.0, 2.6),
    BRAND("品牌溢价", "所有收益 ×1.25", Branch.CAPITAL, WHOLESALE, 5, 12000.0, 2.7),
    IPO_PREP("上市辅导", "上市时多拿 20% 股份", Branch.CAPITAL, BRAND, 3, 60000.0, 3.0),

    // Saved by position, so new nodes go last; the panel groups them by branch.
    KNOCK("撞击连锁", "瓶子被撞翻的概率 +10%，连锁多传 1 层", Branch.COMBO, BIG_HAND, 3, 40000.0, 2.8);

    fun cost(level: Int) = baseCost * growth.pow(level)

    companion object {
        val totalLevels = entries.sumOf { it.max }
    }
}

/** Active abilities: bought once with money, then cast from charges that refill over time. */
enum class Ability(val zh: String, val desc: String, val unlockCost: Double, val recharge: Float, val duration: Float) {
    SLAM("拍桌", "猛拍桌面，所有瓶子一起起跳，立住率大增，收益 ×3", 1.5e3, 30f, 0f),
    BOWLING("保龄球", "一颗保龄球从最挤的一排滚过，撞到的瓶子全部弹起，收益 ×4", 3.0e4, 60f, 2.2f),
    WHIRL("旋风", "一股小旋风在桌上游走，卷起沿途所有瓶子，收益 ×1.5", 6.0e5, 45f, 8f),
    RAIN("金瓶雨", "天上落下一阵金瓶，每个都稳稳立住，收益 ×2", 1.2e7, 60f, 5f),
    CHAIN("连锁反应", "10 秒内，落地的瓶子必定撞翻身边的瓶子，连锁最多传 8 层，收益 ×1.5", 2.5e8, 75f, 10f),
    ROCKET("火箭发射", "所有瓶子冲上高空，再整齐落回、全部立住，收益 ×5", 5.0e9, 120f, 0f);

    /** Bottle caps that refill every charge at once; the sink for caps once the tree is full. */
    val refillCost: Double
        get() = 300.0 * 4.0.pow(ordinal)
}

enum class Achievement(val zh: String, val desc: String) {
    FIRST_STAND("第一次立住", "让一个瓶子稳稳立住"),
    FLIPS_100("小试身手", "累计翻瓶 100 次"),
    FLIPS_10K("翻瓶熟练工", "累计翻瓶 10,000 次"),
    FLIPS_100K("翻瓶宗师", "累计翻瓶 100,000 次"),
    HEADSTAND("倒立！", "让瓶子瓶盖朝下立住"),
    GOLDEN("金瓶", "翻出一个金瓶"),
    COMBO_25("手感火热", "连击达到 25"),
    COMBO_75("停不下来", "连击达到 75"),
    EARN_1M("小目标", "累计赚到 $1M"),
    EARN_1B("十亿俱乐部", "累计赚到 $1B"),
    EARN_1T("万亿帝国", "累计赚到 $1T"),
    FIRST_BOT("第一位帮手", "雇一个帮手"),
    BOTS_25("帮手小队", "同时拥有 25 个帮手"),
    BOTS_50("全自动工坊", "同时拥有 50 个帮手"),
    RECYCLER("变废为宝", "买下瓶盖回收机"),
    CAPS_100K("瓶盖大王", "累计回收 100K 个瓶盖"),
    BOWLING("全中！", "第一次掷出保龄球"),
    ALL_ABILITIES("能力全开", "解锁全部 6 个能力"),
    SKILL_TREE("技能大师", "点满整棵技能树"),
    QUANTUM("薛定谔的瓶", "买下第一个量子瓶"),
    COLLECTOR("翻瓶大亨", "每种瓶子都买满"),
    IPO("敲钟上市", "完成第一次上市"),
}
