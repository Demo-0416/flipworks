package dev.flipworks.game

import androidx.compose.runtime.Immutable
import dev.flipworks.sim.Ability
import dev.flipworks.sim.Achievement
import dev.flipworks.sim.Num
import dev.flipworks.sim.Rules
import dev.flipworks.sim.Rules.abilityAvailable
import dev.flipworks.sim.Rules.botCost
import dev.flipworks.sim.Rules.botMax
import dev.flipworks.sim.Rules.comboCap
import dev.flipworks.sim.Rules.comboMultiplier
import dev.flipworks.sim.Rules.comboWindow
import dev.flipworks.sim.Rules.globalMultiplier
import dev.flipworks.sim.Rules.headstandChance
import dev.flipworks.sim.Rules.ipoReady
import dev.flipworks.sim.Rules.ipoShares
import dev.flipworks.sim.Rules.maxCharges
import dev.flipworks.sim.Rules.rechargeSeconds
import dev.flipworks.sim.Rules.skillAvailable
import dev.flipworks.sim.Rules.tierCost
import dev.flipworks.sim.Rules.tierMultiplier
import dev.flipworks.sim.Rules.upgradeAvailable
import dev.flipworks.sim.Rules.uprightChance
import dev.flipworks.sim.Skill
import dev.flipworks.sim.Tier
import dev.flipworks.sim.Upgrade
import dev.flipworks.sim.Workshop
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Everything the panels show, rebuilt a few times a second on the frame loop, which shares its
 * thread with the panels. Each panel reads its own part, numbers arrive already formatted and
 * gauges rounded to what a bar can show, so a part that would look the same compares equal and
 * its panel is skipped rather than laid out and redrawn. Parts for hidden panels are not rebuilt.
 */
@Immutable
data class UiModel(
    val ready: Boolean = false,
    val screen: Screen = Screen.TITLE,
    val hud: HudModel = HudModel(),
    val purse: Purse = Purse(),
    val shop: ShopModel = ShopModel(),
    val company: CompanyModel = CompanyModel(),
    val powers: PowersModel = PowersModel(),
    val menu: MenuModel = MenuModel(),
) {
    companion object {
        fun of(shop: Workshop, toast: String?, screen: Screen, back: Screen, offline: Double, last: UiModel): UiModel {
            // The first build fills every part, so a panel never opens on placeholders.
            val play = screen == Screen.PLAY || !last.ready
            val menu = screen != Screen.PLAY || !last.ready
            return UiModel(
                ready = true,
                screen = screen,
                hud = if (play) hud(shop, toast) else last.hud,
                purse = if (play) purse(shop) else last.purse,
                shop = if (play) shop(shop) else last.shop,
                company = if (play) company(shop) else last.company,
                powers = if (play) powers(shop) else last.powers,
                menu = if (menu) menu(shop, screen, back, offline) else last.menu,
            )
        }

        private fun hud(shop: Workshop, toast: String?): HudModel {
            val l = shop.ledger
            return HudModel(
                money = Num.money(l.money),
                rate = Num.money(shop.incomeRate),
                caps = if (l.recycler) Num.short(l.caps) else null,
                sharePercent = (Rules.SHARE_BONUS * l.shares * 100).toInt(),
                combo = shop.combo,
                comboFraction = if (shop.combo > 0) gauge(shop.comboLeft / l.comboWindow()) else 0f,
                comboPercent = ((l.comboMultiplier(shop.combo) - 1.0) * 100).toInt(),
                toast = toast,
                hint = hint(shop),
            )
        }

        private fun purse(shop: Workshop) = Purse(Num.money(shop.ledger.money), if (shop.ledger.recycler) Num.short(shop.ledger.caps) else null)

        private fun shop(shop: Workshop): ShopModel {
            val l = shop.ledger
            return ShopModel(
                tiers =
                    Tier.entries.filter { l.visible(it) }.map {
                        val cost = l.tierCost(it)
                        val maxed = l.owned(it) >= it.max
                        TierRow(it, l.owned(it), cost, it.value * l.tierMultiplier(it) * l.globalMultiplier(), !maxed && l.money >= cost, maxed)
                    },
                bots = l.bots,
                botMax = l.botMax(),
                botCost = l.botCost(),
                canBuyBot = l.bots < l.botMax() && l.money >= l.botCost(),
                recycler = l.recycler,
                canBuyRecycler = !l.recycler && l.money >= Rules.RECYCLER_COST,
                upgrades =
                    Upgrade.entries.filter { l.upgradeAvailable(it) }.map {
                        val level = l.level(it)
                        val maxed = level >= it.max
                        val cost = it.cost(level)
                        UpgradeRow(it, level, cost, !maxed && l.money >= cost, maxed)
                    },
                skills =
                    Skill.entries.filter { it != Skill.ROOT }.map {
                        val level = l.level(it)
                        val maxed = level >= it.max
                        val cost = it.cost(level)
                        val available = l.skillAvailable(it)
                        SkillRow(it, level, cost, available, available && !maxed && l.caps >= cost, maxed)
                    },
                skillLevels = l.skillLevels - l.level(Skill.ROOT),
                achievements = Achievement.entries.map { l.has(it) },
            )
        }

        private fun company(shop: Workshop): CompanyModel {
            val l = shop.ledger
            return CompanyModel(
                ipoReady = l.ipoReady(),
                ipoShares = l.ipoShares(),
                ipoProgress = ((l.runEarned / Rules.IPO_THRESHOLD).toFloat().coerceIn(0f, 1f) * 1000f).roundToInt() / 1000f,
                stats = stats(shop),
            )
        }

        private fun powers(shop: Workshop): PowersModel {
            val l = shop.ledger
            return PowersModel(
                abilities =
                    Ability.entries.map {
                        val unlocked = l.unlocked(it)
                        val charges = l.charges[it.ordinal]
                        val max = l.maxCharges()
                        AbilityRow(
                            ability = it,
                            unlocked = unlocked,
                            offered = !unlocked && l.abilityAvailable(it),
                            canUnlock = !unlocked && l.abilityAvailable(it) && l.money >= it.unlockCost,
                            charges = charges,
                            maxCharges = max,
                            recharge = if (charges >= max) 1f else gauge(shop.recharge[it.ordinal] / l.rechargeSeconds(it)),
                            active = (shop.active[it.ordinal] * 10f).roundToInt() / 10f,
                            canCast = shop.canCast(it),
                            canRefill = unlocked && charges < max && l.caps >= it.refillCost,
                            lastPayoff = shop.lastPayoff[it.ordinal].takeIf { v -> v > 0.0 }?.let(Num::money),
                        )
                    },
                recycler = l.recycler,
                autoCast = l.autoCast,
            )
        }

        private fun menu(shop: Workshop, screen: Screen, back: Screen, offline: Double): MenuModel {
            val l = shop.ledger
            return MenuModel(
                screen = screen,
                back = back,
                hasProgress = l.flips > 0 || l.ipos > 0,
                tableRaise = l.tableRaise,
                bottles = l.totalBottles,
                bots = l.bots,
                shares = l.shares,
                money = Num.money(l.money),
                rate = if (shop.incomeRate > 0.0) Num.money(shop.incomeRate) else null,
                offline = if (offline > 0.0) Num.money(offline) else null,
                autoCast = l.autoCast,
                music = l.music,
                sound = l.sound,
            )
        }

        /** A bar's fill, rounded to steps finer than a panel can draw. */
        private fun gauge(v: Float) = (v.coerceIn(0f, 1f) * GAUGE_STEPS).roundToInt() / GAUGE_STEPS.toFloat()

        private const val GAUGE_STEPS = 40

        private fun stats(shop: Workshop): List<Pair<String, String>> {
            val l = shop.ledger
            fun pct(v: Double) = String.format(Locale.US, "%.1f%%", v * 100.0)
            return listOf(
                "累计翻瓶" to Num.short(l.flips.toDouble()),
                "立住" to Num.short(l.uprights.toDouble()),
                "倒立" to Num.short(l.headstands.toDouble()),
                "金瓶" to Num.short(l.goldens.toDouble()),
                "最高连击" to "${l.bestCombo}（上限 ${l.comboCap()}）",
                "立住率" to pct(l.uprightChance()),
                "倒立率" to pct(l.headstandChance()),
                "本轮收入" to Num.money(l.runEarned),
                "累计收入" to Num.money(l.totalEarned),
                "能力收入" to Num.money(l.abilityEarned) + if (l.totalEarned > 0.0) "（${(l.abilityEarned / l.totalEarned * 100).toInt()}%）" else "",
                "累计瓶盖" to Num.short(l.capsEarned),
                "股份" to "${l.shares}（收益 +${(Rules.SHARE_BONUS * l.shares * 100).toInt()}%）",
                "上市次数" to "${l.ipos}",
                "能力施放" to Num.short(l.casts.toDouble()),
                "游戏时长" to Num.clock(l.playSeconds),
            )
        }

        /** The next thing a new player should try, until they have found their way around. */
        private fun hint(shop: Workshop): String? {
            val l = shop.ledger
            return when {
                l.flips < 3 -> "用射线指着桌面按住扳机（或捏合手指）拖动光圈，扫过瓶子就能把它翻起来"
                l.uprights < 3 -> "瓶子立住才有收入，倒在桌上不算。继续翻！"
                l.owned(Tier.WATER) < 3 && l.money >= Tier.WATER.baseCost -> "左边的商店能买更多瓶子，桌上瓶子越多赚得越快"
                l.bots == 0 && l.money >= Rules.BOT_BASE_COST -> "在商店雇一个帮手，它会自己飞过去翻瓶"
                !l.recycler && l.money >= Rules.RECYCLER_COST * 0.8 -> "攒到 $1,000 买下瓶盖回收机：立住的瓶子会掉瓶盖，瓶盖能点技能树"
                l.recycler && l.skillLevels <= 1 && l.caps >= Skill.STEADY.baseCost -> "瓶盖够了，打开商店的「技能」页点第一个技能"
                !l.unlocked(Ability.SLAM) && l.money >= Ability.SLAM.unlockCost -> "右边的能力面板可以解锁「拍桌」，充满后会自动施放"
                l.ipoReady() && l.ipos == 0 -> "本轮收入够上市了：在商店「公司」页敲钟上市，换取永久的收益加成"
                else -> null
            }
        }
    }
}

/** The sign over the far edge of the table. */
@Immutable
data class HudModel(
    val money: String = "",
    val rate: String = "",
    /** Bottle caps, once the recycler is bought. */
    val caps: String? = null,
    val sharePercent: Int = 0,
    val combo: Int = 0,
    val comboFraction: Float = 0f,
    val comboPercent: Int = 0,
    val toast: String? = null,
    val hint: String? = null,
)

/** Money and caps on the shop's header and skill tab; apart so a payout does not rebuild the shelves. */
@Immutable data class Purse(val money: String = "", val caps: String? = null)

@Immutable
data class ShopModel(
    val tiers: List<TierRow> = emptyList(),
    val bots: Int = 0,
    val botMax: Int = 0,
    val botCost: Double = 0.0,
    val canBuyBot: Boolean = false,
    val recycler: Boolean = false,
    val canBuyRecycler: Boolean = false,
    val upgrades: List<UpgradeRow> = emptyList(),
    val skills: List<SkillRow> = emptyList(),
    val skillLevels: Int = 0,
    val achievements: List<Boolean> = emptyList(),
)

/** The shop's company tab, whose statistics change with nearly every flip. */
@Immutable
data class CompanyModel(
    val ipoReady: Boolean = false,
    val ipoShares: Int = 0,
    val ipoProgress: Float = 0f,
    val stats: List<Pair<String, String>> = emptyList(),
)

@Immutable data class PowersModel(val abilities: List<AbilityRow> = emptyList(), val recycler: Boolean = false, val autoCast: Boolean = true)

/** The title and settings screens. */
@Immutable
data class MenuModel(
    val screen: Screen = Screen.TITLE,
    /** Where leaving the settings goes back to. */
    val back: Screen = Screen.PLAY,
    /** Whether there is a run worth continuing, as opposed to a brand new save. */
    val hasProgress: Boolean = false,
    val tableRaise: Int = 0,
    val bottles: Int = 0,
    val bots: Int = 0,
    val shares: Int = 0,
    val money: String = "",
    /** Income per second; null while the run is paused and nothing is coming in. */
    val rate: String? = null,
    /** What the helpers earned while the game was closed, if anything. */
    val offline: String? = null,
    val autoCast: Boolean = true,
    val music: Boolean = true,
    val sound: Boolean = true,
)

data class TierRow(val tier: Tier, val owned: Int, val cost: Double, val payout: Double, val canBuy: Boolean, val maxed: Boolean)

data class UpgradeRow(val upgrade: Upgrade, val level: Int, val cost: Double, val canBuy: Boolean, val maxed: Boolean)

data class SkillRow(val skill: Skill, val level: Int, val cost: Double, val available: Boolean, val canBuy: Boolean, val maxed: Boolean)

data class AbilityRow(
    val ability: Ability,
    val unlocked: Boolean,
    val offered: Boolean,
    val canUnlock: Boolean,
    val charges: Int,
    val maxCharges: Int,
    val recharge: Float,
    val active: Float,
    val canCast: Boolean,
    val canRefill: Boolean,
    /** What the last cast earned, once one has finished. */
    val lastPayoff: String? = null,
)
