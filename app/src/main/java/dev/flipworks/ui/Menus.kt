package dev.flipworks.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import dev.flipworks.game.GameActions
import dev.flipworks.game.GameSession
import dev.flipworks.game.MenuModel
import dev.flipworks.game.Screen
import dev.flipworks.sim.Tier

/** The panel in front of the table whenever the game is not being played: the title or settings. */
@Composable
fun MenuPanel(ready: Boolean, model: MenuModel, actions: GameActions) {
    WoodPanel(700.dp) {
        when {
            !ready -> Body("正在搭工坊…", Modifier.fillMaxWidth(), align = TextAlign.Center)
            model.screen == Screen.SETTINGS -> Settings(model, actions)
            else -> Title(model, actions)
        }
    }
}

@Composable
private fun Title(model: MenuModel, actions: GameActions) {
    var confirming by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("翻瓶工坊", color = GameColors.Ink, style = PicoTheme.typography.displayMedium, fontWeight = FontWeight.Black)
        Text("F L I P W O R K S", color = GameColors.InkSoft, style = PicoTheme.typography.titleSmall, fontWeight = FontWeight.Bold, letterSpacing = 4.sp)
        Gap(8.dp)
        // The eight bottles of the game stand on a shelf under the name.
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Bottom) {
            for (t in Tier.entries) BottleIcon(t, Modifier.size(width = 26.dp, height = 70.dp))
        }
        Rule()
        Gap(4.dp)
        Body("把瓶子翻起来，立住就有钱。雇帮手、点技能、敲钟上市。", align = TextAlign.Center)
    }
    if (model.hasProgress) {
        PaperCard {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Heading("你的工坊")
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Figure("资金", model.money)
                    // The workshop is paused on this screen, so its live rate would read zero.
                    model.rate?.let { Figure("每秒", it) }
                    Figure("瓶子", "${model.bottles}")
                    Figure("帮手", "${model.bots}")
                    if (model.shares > 0) Figure("股份", "${model.shares}")
                }
                model.offline?.let {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CoinIcon()
                        Body("  离线期间帮手们赚了 $it", color = GameColors.GoldDeep)
                    }
                }
            }
        }
    }
    if (confirming) {
        ConfirmWipe(onCancel = { confirming = false }, onWipe = actions::newGame)
        return
    }
    ChunkyButton(if (model.hasProgress) "继续游戏" else "开始游戏", actions::start, Modifier.fillMaxWidth())
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ChunkyButton("设置", { actions.show(Screen.SETTINGS) }, Modifier.weight(1f), kind = ButtonKind.CALM)
        if (model.hasProgress) ChunkyButton("新游戏", { confirming = true }, Modifier.weight(1f), kind = ButtonKind.PLAIN)
    }
    Small("射线指着桌面按住扳机，或伸手掠过桌面，扫过瓶子就能把它翻起来", Modifier.fillMaxWidth())
}

/** Asks before the save is wiped; nothing else in the game is this hard to undo. */
@Composable
private fun ConfirmWipe(onCancel: () -> Unit, onWipe: () -> Unit) {
    PaperCard(glow = true) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Heading("清空存档，从头开始？")
            Body("资金、瓶子、帮手、技能树、股份和成就都会清空，设置会保留。")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ChunkyButton("取消", onCancel, Modifier.weight(1f), kind = ButtonKind.PLAIN)
                ChunkyButton("清空重来", onWipe, Modifier.weight(1f), kind = ButtonKind.DANGER)
            }
        }
    }
}

@Composable
private fun Figure(label: String, value: String) {
    Column {
        Small(label)
        Text(value, color = GameColors.Ink, style = PicoTheme.typography.titleMedium, fontWeight = FontWeight.Black, maxLines = 1)
    }
}

@Composable
private fun Settings(model: MenuModel, actions: GameActions) {
    var confirming by remember { mutableStateOf(false) }
    val back = model.back
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("设置", color = GameColors.Ink, style = PicoTheme.typography.headlineMedium, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
        ChunkyButton(if (back == Screen.TITLE) "返回标题" else "继续游戏", { actions.show(back) }, kind = ButtonKind.GO, small = true)
    }
    Rule()
    Heading("声音")
    GameToggle("背景音乐", model.music, actions::setMusic)
    GameToggle("音效", model.sound, actions::setSound)
    Rule()
    Heading("桌子")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Text("桌子高度", color = GameColors.Ink, style = PicoTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Small(
                when {
                    model.tableRaise > 0 -> "比默认高 ${model.tableRaise} 厘米"
                    model.tableRaise < 0 -> "比默认低 ${-model.tableRaise} 厘米"
                    else -> "默认高度：桌面在眼睛下方约 62 厘米"
                },
            )
        }
        StepButton(plus = false, "桌子降低 $RAISE_STEP 厘米", { actions.raiseTable(-RAISE_STEP) }, enabled = model.tableRaise > -GameSession.MAX_RAISE_CM)
        Text(
            if (model.tableRaise > 0) "+${model.tableRaise}" else "${model.tableRaise}",
            color = GameColors.Ink,
            style = PicoTheme.typography.titleLarge,
            fontWeight = FontWeight.Black,
            modifier = Modifier.width(56.dp),
            textAlign = TextAlign.Center,
        )
        StepButton(plus = true, "桌子升高 $RAISE_STEP 厘米", { actions.raiseTable(RAISE_STEP) }, enabled = model.tableRaise < GameSession.MAX_RAISE_CM)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Text("把桌子摆回面前", color = GameColors.Ink, style = PicoTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Small("走动或换了座位后用：桌子挪回你身前，朝向不变；只有你转过身时它才跟着转", maxLines = 2)
        }
        ChunkyButton("摆桌", actions::recenter, kind = ButtonKind.CALM, small = true)
    }
    Rule()
    Heading("玩法")
    GameToggle("能力充满时自动施放", model.autoCast, actions::setAutoCast)
    if (back == Screen.PLAY) {
        Rule()
        if (confirming) {
            ConfirmWipe(onCancel = { confirming = false }, onWipe = actions::newGame)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ChunkyButton("回到标题", { actions.show(Screen.TITLE) }, Modifier.weight(1f), kind = ButtonKind.PLAIN)
                ChunkyButton("重置存档", { confirming = true }, Modifier.weight(1f), kind = ButtonKind.DANGER)
            }
        }
    }
    Spacer(Modifier.size(2.dp))
}

private const val RAISE_STEP = 2
