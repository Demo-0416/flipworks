package dev.flipworks.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import dev.flipworks.game.AbilityRow
import dev.flipworks.game.CompanyModel
import dev.flipworks.game.GameActions
import dev.flipworks.game.HudModel
import dev.flipworks.game.PowersModel
import dev.flipworks.game.Purse
import dev.flipworks.game.Screen
import dev.flipworks.game.ShopModel
import dev.flipworks.game.SkillRow
import dev.flipworks.sim.Achievement
import dev.flipworks.sim.Branch
import dev.flipworks.sim.Num
import dev.flipworks.sim.Rules
import dev.flipworks.sim.Skill
import java.util.Locale

private const val CAP = "◎"

// ---------------------------------------------------------------- heads-up display

/** Money, income, caps and combo on a sign over the far edge of the table, with the settings button. */
@Composable
fun HudPanel(model: HudModel, actions: GameActions) {
    WoodPanel(660.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            CoinIcon(Modifier.size(40.dp))
            Column(Modifier.weight(1f)) {
                Small("资金")
                Text(model.money, color = GameColors.Ink, style = PicoTheme.typography.displaySmall, fontWeight = FontWeight.Black, maxLines = 1)
            }
            Stat("每秒", model.rate)
            model.caps?.let { Stat("瓶盖", CAP + it) }
            if (model.sharePercent > 0) Stat("股份", "+${model.sharePercent}%")
            ChunkyButton("设置", { actions.show(Screen.SETTINGS) }, kind = ButtonKind.PLAIN, small = true)
        }
        if (model.combo > 1) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("连击 ×${model.combo}", color = GameColors.Pink, style = PicoTheme.typography.titleMedium, fontWeight = FontWeight.Black, modifier = Modifier.width(150.dp))
                Meter(model.comboFraction, GameColors.Pink, Modifier.weight(1f), height = 12.dp)
                Body("收益 +${model.comboPercent}%", Modifier.width(110.dp), align = TextAlign.End)
            }
        }
        val toast = model.toast
        if (toast != null) {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(GameColors.Gold).padding(horizontal = 14.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                Text(toast, color = GameColors.Ink, style = PicoTheme.typography.titleSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            }
        } else {
            model.hint?.let { Body(it, Modifier.fillMaxWidth(), align = TextAlign.Center) }
        }
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.End) {
        Small(label)
        Text(value, color = GameColors.Ink, style = PicoTheme.typography.titleMedium, fontWeight = FontWeight.Black, maxLines = 1)
    }
}

// ---------------------------------------------------------------- shop

private val TABS = listOf("商店", "升级", "技能", "成就", "公司")

/** The shop on the left of the table: bottles and helpers, upgrades, skill tree, achievements, company. */
@Composable
fun ShopPanel(purse: Purse, model: ShopModel, company: CompanyModel, actions: GameActions) {
    var tab by remember { mutableIntStateOf(0) }
    WoodPanel(
        680.dp,
        header = {
            WoodTitle("翻瓶工坊") {
                CoinIcon()
                Text(" " + purse.money, color = GameColors.OnWood, style = PicoTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                purse.caps?.let {
                    Spacer(Modifier.width(12.dp))
                    CapIcon()
                    Text(" $it", color = GameColors.OnWood, style = PicoTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }
            }
            GameTabs(TABS, tab) { tab = it }
        },
    ) {
        Column(modifier = Modifier.fillMaxWidth().height(520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (tab) {
                0 -> StoreTab(model, actions)
                1 -> UpgradeTab(model, actions)
                2 -> SkillTab(model, purse.caps, actions)
                3 -> AchievementTab(model)
                else -> CompanyTab(company, actions)
            }
        }
    }
}

@Composable
private fun StoreTab(model: ShopModel, actions: GameActions) {
    for (row in model.tiers) {
        val t = row.tier
        PaperCard(glow = row.canBuy) {
            BottleIcon(t)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Heading(t.zh)
                    Small("${row.owned}/${t.max}")
                    Spacer(Modifier.weight(1f))
                    Small("立住 +${Num.money(row.payout)}", color = GameColors.GoldDeep)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Tag(t.trait.zh, traitColor(t))
                    Small(t.trait.desc, Modifier.weight(1f), color = GameColors.InkSoft, maxLines = 2)
                }
            }
            Spacer(Modifier.width(12.dp))
            if (row.maxed) Tag("已满", GameColors.Green) else ChunkyButton(Num.money(row.cost), { actions.buyTier(t) }, enabled = row.canBuy, small = true)
        }
    }
    PaperCard(glow = model.canBuyBot) {
        BotIcon()
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Heading("帮手")
                Small("${model.bots}/${model.botMax}")
            }
            Small("小飞机器人，自己挑瓶子翻，离线时也在干活", color = GameColors.InkSoft, maxLines = 2)
        }
        Spacer(Modifier.width(12.dp))
        if (model.bots >= model.botMax) Tag("已满", GameColors.Green) else ChunkyButton(Num.money(model.botCost), actions::buyBot, enabled = model.canBuyBot, small = true)
    }
    if (!model.recycler) {
        PaperCard(glow = model.canBuyRecycler) {
            CapIcon(Modifier.size(44.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Heading("瓶盖回收机")
                Small("立住的瓶子会掉瓶盖，瓶盖用来点技能、给能力充能", color = GameColors.InkSoft, maxLines = 2)
            }
            Spacer(Modifier.width(12.dp))
            ChunkyButton(Num.money(Rules.RECYCLER_COST), actions::buyRecycler, enabled = model.canBuyRecycler, small = true)
        }
    }
}

@Composable
private fun UpgradeTab(model: ShopModel, actions: GameActions) {
    if (model.upgrades.isEmpty()) Body("先翻几个瓶子攒点钱")
    for (row in model.upgrades) {
        PaperCard(glow = row.canBuy) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Heading(row.upgrade.zh)
                    Small("Lv${row.level}/${row.upgrade.max}")
                }
                Small(row.upgrade.desc, color = GameColors.InkSoft)
                Meter(row.level / row.upgrade.max.toFloat(), GameColors.Teal, Modifier.fillMaxWidth(0.8f), height = 8.dp)
            }
            Spacer(Modifier.width(12.dp))
            if (row.maxed) Tag("已满", GameColors.Green) else ChunkyButton(Num.money(row.cost), { actions.buyUpgrade(row.upgrade) }, enabled = row.canBuy, small = true)
        }
    }
}

@Composable
private fun SkillTab(model: ShopModel, caps: String?, actions: GameActions) {
    if (!model.recycler) {
        Body("买下瓶盖回收机后开放技能树。立住的瓶子会掉瓶盖，瓶盖就是技能点。")
        return
    }
    var selected by remember { mutableStateOf(Skill.STEADY) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        CapIcon()
        Body(" ${caps.orEmpty()} · 已点 ${model.skillLevels}/${Skill.totalLevels - 1}")
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (branch in Branch.entries) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(branch.zh, color = GameColors.Ink, style = PicoTheme.typography.labelLarge, fontWeight = FontWeight.Black, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center, maxLines = 1)
                for (node in model.skills.filter { it.skill.branch == branch }) SkillCard(node, node.skill == selected) { selected = node.skill }
            }
        }
    }
    model.skills.firstOrNull { it.skill == selected }?.let { node ->
        PaperCard(glow = node.canBuy) {
            Column(Modifier.weight(1f)) {
                Heading("${node.skill.zh}  Lv${node.level}/${node.skill.max}")
                Small(node.skill.desc, color = GameColors.InkSoft)
                if (!node.available) Small("需要先点「${node.skill.requires?.zh}」")
            }
            Spacer(Modifier.width(12.dp))
            if (node.maxed) Tag("满级", GameColors.Green) else ChunkyButton(CAP + Num.short(node.cost), { actions.buySkill(node.skill) }, enabled = node.canBuy, small = true)
        }
    }
}

@Composable
private fun SkillCard(node: SkillRow, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val fill =
        when {
            node.maxed -> GameColors.Gold
            node.level > 0 -> GameColors.PaperDeep
            node.available -> GameColors.Paper
            else -> GameColors.PaperLine
        }
    Column(
        modifier =
            Modifier.fillMaxWidth()
                .clip(shape)
                .background(fill)
                .border(if (selected) 3.dp else 1.dp, if (selected) ButtonKind.GO.face else GameColors.PaperLine, shape)
                .spatialHoverEffect()
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = 4.dp, vertical = 7.dp)
                .semantics { contentDescription = "${node.skill.zh} 等级 ${node.level}" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(node.skill.zh, color = if (node.available || node.level > 0) GameColors.Ink else GameColors.InkFaint, style = PicoTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
        Small("${node.level}/${node.skill.max}", color = if (node.maxed) GameColors.Ink else GameColors.InkSoft)
        if (!node.maxed) Small(CAP + Num.short(node.cost), color = if (node.canBuy) GameColors.Green else GameColors.InkFaint, maxLines = 1)
    }
}

@Composable
private fun AchievementTab(model: ShopModel) {
    Body("已获得 ${model.achievements.count { it }}/${Achievement.entries.size}")
    for (pair in Achievement.entries.chunked(2)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (a in pair) {
                val done = model.achievements.getOrElse(a.ordinal) { false }
                PaperCard(Modifier.weight(1f), glow = false) {
                    Box(Modifier.size(28.dp).clip(CircleShape).background(if (done) GameColors.Gold else GameColors.PaperLine).border(2.dp, if (done) GameColors.GoldDeep else GameColors.InkFaint.copy(alpha = 0.4f), CircleShape), contentAlignment = Alignment.Center) {
                        if (done) Text("★", color = GameColors.GoldDeep, style = PicoTheme.typography.labelLarge, fontWeight = FontWeight.Black)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(a.zh, color = if (done) GameColors.Ink else GameColors.InkFaint, style = PicoTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
                        Small(a.desc, maxLines = 2)
                    }
                }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun CompanyTab(model: CompanyModel, actions: GameActions) {
    PaperCard(glow = model.ipoReady) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Heading("敲钟上市")
            Small(
                "本轮收入达到 ${Num.money(Rules.IPO_THRESHOLD)} 就能上市：桌上的瓶子、帮手、资金和升级清零，换来股份。每股让所有收益永久 +5%。瓶盖、技能树、能力和成就都会保留。",
                color = GameColors.InkSoft,
            )
            Meter(model.ipoProgress, GameColors.Gold, Modifier.fillMaxWidth(), height = 14.dp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Body(if (model.ipoReady) "现在上市可得 ${model.ipoShares} 股" else "进度 ${String.format(Locale.US, "%.1f", model.ipoProgress * 100f)}%", Modifier.weight(1f), color = GameColors.Ink)
                ChunkyButton("敲钟上市", actions::goPublic, enabled = model.ipoReady, small = true)
            }
        }
    }
    Heading("统计")
    for (pair in model.stats.chunked(2)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            for ((label, value) in pair) {
                Row(Modifier.weight(1f)) {
                    Body(label, Modifier.weight(1f))
                    Body(value, color = GameColors.Ink)
                }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

// ---------------------------------------------------------------- abilities

/** Abilities on the right of the table: unlock, cast, refill with caps. */
@Composable
fun PowersPanel(model: PowersModel, actions: GameActions) {
    WoodPanel(560.dp, header = { WoodTitle("主动能力") }) {
        for (row in model.abilities) AbilityCard(row, model.recycler, actions)
        GameToggle("充满时自动施放", model.autoCast, actions::setAutoCast)
    }
}

@Composable
private fun AbilityCard(row: AbilityRow, recycler: Boolean, actions: GameActions) {
    val a = row.ability
    PaperCard(glow = row.canCast || row.canUnlock) {
        if (!row.unlocked && !row.offered) {
            AbilitySeal(a, lit = false, size = 44.dp)
            Spacer(Modifier.width(12.dp))
            Column {
                Heading("？？？")
                Small("解锁上一个能力后开放")
            }
            return@PaperCard
        }
        AbilitySeal(a, lit = row.unlocked)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Heading(a.zh)
            Small(a.desc, color = GameColors.InkSoft, maxLines = 2)
            if (row.unlocked) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CapPips(row.charges, row.maxCharges)
                    if (row.charges < row.maxCharges) Meter(row.recharge, GameColors.Teal, Modifier.weight(1f), height = 8.dp) else Small("已充满")
                }
                row.lastPayoff?.let { Small("上一次赚了 $it", color = GameColors.GoldDeep) }
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            when {
                !row.unlocked -> ChunkyButton("解锁 ${Num.money(a.unlockCost)}", { actions.unlockAbility(a) }, enabled = row.canUnlock, small = true)
                row.active > 0f -> Tag("生效中 ${String.format(Locale.US, "%.1f", row.active)}秒", GameColors.Green)
                else -> ChunkyButton("施放", { actions.cast(a) }, enabled = row.canCast, small = true)
            }
            if (row.unlocked && row.charges < row.maxCharges && recycler) {
                ChunkyButton("$CAP${Num.short(a.refillCost)} 充满", { actions.refill(a) }, kind = ButtonKind.CALM, enabled = row.canRefill, small = true)
            }
        }
    }
}
