package dev.flipworks.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import dev.flipworks.render.BottleStyle
import dev.flipworks.sim.Ability
import dev.flipworks.sim.Tier

/**
 * Flipworks' own look: a walnut workshop frame around cream paper, with chunky toy-like buttons
 * that sink when pressed. Every panel is built from these pieces so the game reads as one thing.
 */
object GameColors {
    val Frame = Color(0xFF3B2414)
    val FrameLight = Color(0xFF5C3920)
    val Grain = Color(0x22FFD9A0)
    val Brass = Color(0xFFD9A949)
    val Plank = Color(0xFF7A4A28)
    val Paper = Color(0xFFFFF4DC)
    val PaperDeep = Color(0xFFF6E5C2)
    val PaperLine = Color(0xFFE4CB9B)
    val Ink = Color(0xFF2E1D10)
    val InkSoft = Color(0xFF7A5C40)
    val InkFaint = Color(0xFFAE9372)
    val OnWood = Color(0xFFFFE9C2)
    val Gold = Color(0xFFFFC94A)
    val GoldDeep = Color(0xFFB8860B)
    val Pink = Color(0xFFE0479E)
    val Green = Color(0xFF3FAE5E)
    val Teal = Color(0xFF2397A8)
}

/** What a button does, which sets its color. */
enum class ButtonKind(val face: Color, val lip: Color) {
    GO(Color(0xFFFF8A2A), Color(0xFFB4541A)),
    CALM(Color(0xFF2FA9BB), Color(0xFF17707D)),
    DANGER(Color(0xFFE5533D), Color(0xFF99301F)),
    PLAIN(Color(0xFFEAD6B0), Color(0xFFBFA57A)),
}

private val DisabledFace = Color(0xFFDCCBAB)
private val DisabledLip = Color(0xFFBBA683)

/** A walnut frame with an optional [header] on the wood and the [content] on paper inside it. */
@Composable
fun WoodPanel(width: Dp, header: (@Composable ColumnScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier =
            Modifier.width(width)
                .clip(RoundedCornerShape(30.dp))
                .background(Brush.verticalGradient(listOf(GameColors.FrameLight, GameColors.Frame)))
                .drawBehind {
                    // A few long grain lines and a brass screw in each corner.
                    for (i in 1..6) {
                        val y = size.height * i / 7f
                        drawLine(GameColors.Grain, Offset(0f, y), Offset(size.width, y + (i % 3 - 1) * 6f), strokeWidth = 2f)
                    }
                    val inset = 15.dp.toPx()
                    for (corner in listOf(Offset(inset, inset), Offset(size.width - inset, inset), Offset(inset, size.height - inset), Offset(size.width - inset, size.height - inset))) {
                        drawCircle(GameColors.Brass, radius = 4.dp.toPx(), center = corner)
                        drawLine(GameColors.Frame, corner - Offset(3f, 3f), corner + Offset(3f, 3f), strokeWidth = 2f)
                    }
                }
                .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        if (header != null) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(top = 4.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = header)
        }
        Column(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(GameColors.Paper).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

/** A panel title lettered on the wood, with room for something on its right. */
@Composable
fun WoodTitle(text: String, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = GameColors.OnWood, style = PicoTheme.typography.headlineSmall, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
        trailing()
    }
}

/** A raised button that sinks onto its lip while pressed. */
@Composable
fun ChunkyButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, kind: ButtonKind = ButtonKind.GO, enabled: Boolean = true, small: Boolean = false) {
    ButtonFrame(onClick, modifier, kind, enabled, small) { label ->
        Text(
            text,
            color = label,
            style = if (small) PicoTheme.typography.labelLarge else PicoTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}

/** A square − or + button; the signs are drawn as bars because a font's minus is a thin dash. */
@Composable
fun StepButton(plus: Boolean, description: String, onClick: () -> Unit, enabled: Boolean = true) {
    ButtonFrame(onClick, Modifier.size(56.dp).semantics { contentDescription = description }, ButtonKind.PLAIN, enabled, small = true) { label ->
        Canvas(Modifier.size(20.dp)) {
            val bar = size.width * 0.24f
            val mid = size.height / 2f
            drawLine(label, Offset(0f, mid), Offset(size.width, mid), bar, StrokeCap.Round)
            if (plus) drawLine(label, Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), bar, StrokeCap.Round)
        }
    }
}

@Composable
private fun ButtonFrame(onClick: () -> Unit, modifier: Modifier, kind: ButtonKind, enabled: Boolean, small: Boolean, content: @Composable (label: Color) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val lip = if (small) 4.dp else 6.dp
    val shape = RoundedCornerShape(if (small) 12.dp else 16.dp)
    val face = if (enabled) kind.face else DisabledFace
    val label = when {
        !enabled -> GameColors.InkFaint
        kind == ButtonKind.PLAIN -> GameColors.Ink
        else -> Color.White
    }
    Box(
        modifier =
            modifier
                .clip(shape)
                .background(if (enabled) kind.lip else DisabledLip)
                // Hover and click share this hit target, after its shape and fill.
                .spatialHoverEffect(enabled = enabled)
                .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        // A button stretched by its caller stretches its face too, not just the lip under it.
        propagateMinConstraints = true,
    ) {
        Box(
            modifier =
                Modifier.padding(top = if (pressed) lip else 0.dp, bottom = if (pressed) 0.dp else lip)
                    .clip(shape)
                    .background(Brush.verticalGradient(listOf(face.copy(alpha = 1f).lighten(0.18f), face)))
                    .padding(horizontal = if (small) 14.dp else 22.dp, vertical = if (small) 7.dp else 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            content(label)
        }
    }
}

/** Index tabs cut into the wood above the paper; the open one is paper colored. */
@Composable
fun GameTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        labels.forEachIndexed { i, label ->
            val open = i == selected
            Box(
                modifier =
                    Modifier.weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (open) GameColors.Paper else GameColors.Plank)
                        .spatialHoverEffect()
                        .clickable(role = Role.Tab, onClick = { onSelect(i) })
                        .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (open) GameColors.Ink else GameColors.OnWood, style = PicoTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

/** A slightly darker sheet on the paper, outlined in orange when it wants attention. */
@Composable
fun PaperCard(modifier: Modifier = Modifier, glow: Boolean = false, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier =
            modifier.fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(GameColors.PaperDeep)
                .border(2.dp, if (glow) ButtonKind.GO.face else GameColors.PaperLine, RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, color = GameColors.Ink, style = PicoTheme.typography.titleMedium, fontWeight = FontWeight.Black)
}

@Composable
fun Body(text: String, modifier: Modifier = Modifier, color: Color = GameColors.InkSoft, maxLines: Int = Int.MAX_VALUE, align: TextAlign = TextAlign.Start) {
    Text(text, modifier = modifier, color = color, style = PicoTheme.typography.labelLarge, maxLines = maxLines, textAlign = align)
}

@Composable
fun Small(text: String, modifier: Modifier = Modifier, color: Color = GameColors.InkFaint, maxLines: Int = Int.MAX_VALUE) {
    Text(text, modifier = modifier, color = color, style = PicoTheme.typography.labelMedium, maxLines = maxLines)
}

/** A rounded bar filled to [fraction]. */
@Composable
fun Meter(fraction: Float, color: Color, modifier: Modifier = Modifier, height: Dp = 10.dp) {
    Box(modifier.height(height).clip(CircleShape).background(GameColors.PaperLine)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).clip(CircleShape).background(color))
    }
}

/** Charges as bottle caps: gold when full, an empty ring when spent. */
@Composable
fun CapPips(filled: Int, total: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(total) { i ->
            val full = i < filled
            Box(
                Modifier.size(14.dp)
                    .clip(CircleShape)
                    .background(if (full) GameColors.Gold else GameColors.PaperLine)
                    .border(2.dp, if (full) GameColors.GoldDeep else GameColors.InkFaint.copy(alpha = 0.5f), CircleShape),
            )
        }
    }
}

/** A small colored tag, for a bottle's trait or a status. */
@Composable
fun Tag(text: String, color: Color) {
    Box(Modifier.clip(RoundedCornerShape(8.dp)).background(color).padding(horizontal = 8.dp, vertical = 2.dp)) {
        Text(text, color = Color.White, style = PicoTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** An on/off switch in the workshop style; the whole row is the target. */
@Composable
fun GameToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit, detail: String? = null) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .spatialHoverEffect()
                .clickable(role = Role.Switch, onClick = { onChange(!checked) })
                .semantics { contentDescription = "$label ${if (checked) "开" else "关"}" }
                .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = GameColors.Ink, style = PicoTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            if (detail != null) Small(detail)
        }
        Box(Modifier.size(width = 64.dp, height = 34.dp).clip(CircleShape).background(if (checked) GameColors.Green else GameColors.PaperLine).padding(4.dp)) {
            Box(Modifier.offset(x = if (checked) 30.dp else 0.dp).size(26.dp).clip(CircleShape).background(Color.White))
        }
    }
}

/** A bottle of [tier] drawn from the same profile its mesh is turned from. */
@Composable
fun BottleIcon(tier: Tier, modifier: Modifier = Modifier) {
    val style = BottleStyle.of(tier)
    Canvas(modifier.size(width = 22.dp, height = 60.dp).semantics { contentDescription = tier.zh }) {
        val h = size.height
        val half = size.width / 2f
        val cx = size.width / 2f
        val path = Path()
        val pts = style.profile
        path.moveTo(cx, h)
        for ((r, y) in pts) path.lineTo(cx + r * half, h - y * h)
        for ((r, y) in pts.asReversed()) path.lineTo(cx - r * half, h - y * h)
        path.close()
        drawPath(path, Color(style.body.toInt()))
        val label = style.label
        if (label != null) {
            clipRect(0f, h - label.endInclusive * h, size.width, h - label.start * h) { drawPath(path, Color(style.labelColor.toInt())) }
        }
        clipRect(0f, 0f, size.width, h - style.capFrom * h) { drawPath(path, Color(style.cap.toInt())) }
        // A highlight down one shoulder, then the outline.
        clipRect(cx - half * 0.55f, h * 0.1f, cx - half * 0.3f, h * 0.75f) { drawPath(path, Color.White.copy(alpha = 0.35f)) }
        drawPath(path, GameColors.Ink.copy(alpha = 0.55f), style = Stroke(width = 1.5.dp.toPx()))
    }
}

/** A round seal for an ability: its first character on its own color. */
@Composable
fun AbilitySeal(ability: Ability, lit: Boolean, size: Dp = 52.dp) {
    val color = if (lit) SEAL_COLORS[ability.ordinal] else GameColors.InkFaint
    Box(
        Modifier.size(size).clip(CircleShape).background(Brush.radialGradient(listOf(color.lighten(0.25f), color))).border(3.dp, GameColors.Frame.copy(alpha = 0.35f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(ability.zh.take(1), color = Color.White, style = PicoTheme.typography.titleLarge, fontWeight = FontWeight.Black)
    }
}

private val SEAL_COLORS =
    listOf(Color(0xFFFF8A2A), Color(0xFF5B3BA6), Color(0xFF2397A8), Color(0xFFE0A81E), Color(0xFFE0479E), Color(0xFFE5533D))

/** One color per trait, so a trait is recognizable across the shop. */
fun traitColor(tier: Tier): Color = TRAIT_COLORS[tier.trait.ordinal]

private val TRAIT_COLORS =
    listOf(
        Color(0xFF5AA7C8),
        Color(0xFF41B36B),
        Color(0xFFE08A1E),
        Color(0xFF8B5CC7),
        Color(0xFFB2412F),
        Color(0xFFC9A227),
        Color(0xFF4B4FC4),
        Color(0xFFD0408F),
    )

/** A helper bot's face: white shell, dark visor, two cyan eyes. */
@Composable
fun BotIcon(modifier: Modifier = Modifier) {
    Canvas(modifier.size(48.dp).semantics { contentDescription = "帮手" }) {
        val r = size.minDimension / 2f
        val c = center
        drawCircle(Color(0xFFF4F1EA), r * 0.92f, c)
        drawCircle(GameColors.Ink.copy(alpha = 0.4f), r * 0.92f, c, style = Stroke(1.5.dp.toPx()))
        drawRoundRect(Color(0xFF102028), topLeft = Offset(c.x - r * 0.62f, c.y - r * 0.32f), size = androidx.compose.ui.geometry.Size(r * 1.24f, r * 0.62f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(r * 0.3f))
        for (side in listOf(-1f, 1f)) drawCircle(Color(0xFF4FE3FF), r * 0.13f, Offset(c.x + side * r * 0.28f, c.y - r * 0.02f))
        drawLine(Color(0xFFD5DEE6), Offset(c.x - r, c.y - r * 0.95f), Offset(c.x + r, c.y - r * 0.95f), strokeWidth = 3.dp.toPx())
    }
}

/** A crimped bottle cap, the second currency. */
@Composable
fun CapIcon(modifier: Modifier = Modifier) {
    Canvas(modifier.size(22.dp).semantics { contentDescription = "瓶盖" }) {
        val r = size.minDimension / 2f
        val teeth = 14
        val path = Path()
        for (i in 0 until teeth * 2) {
            val a = i * Math.PI.toFloat() / teeth
            val rr = if (i % 2 == 0) r else r * 0.84f
            val p = Offset(center.x + kotlin.math.cos(a) * rr, center.y + kotlin.math.sin(a) * rr)
            if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
        }
        path.close()
        drawPath(path, Color(0xFFD8DDE2))
        drawPath(path, GameColors.Ink.copy(alpha = 0.45f), style = Stroke(1.dp.toPx()))
        drawCircle(Color(0xFFE5533D), r * 0.55f, center)
    }
}

/** A gold coin with a dollar mark, for money. */
@Composable
fun CoinIcon(modifier: Modifier = Modifier) {
    Box(modifier.size(22.dp).clip(CircleShape).background(Brush.radialGradient(listOf(Color(0xFFFFE58A), GameColors.Gold))).border(2.dp, GameColors.GoldDeep, CircleShape), contentAlignment = Alignment.Center) {
        Text("$", color = GameColors.GoldDeep, style = PicoTheme.typography.labelMedium, fontWeight = FontWeight.Black)
    }
}

/** A thin rule across the paper between sections. */
@Composable
fun Rule() = Box(Modifier.fillMaxWidth().height(2.dp).background(GameColors.PaperLine))

@Composable
fun Gap(height: Dp) = Spacer(Modifier.height(height))

private fun Color.lighten(amount: Float) = Color(red + (1f - red) * amount, green + (1f - green) * amount, blue + (1f - blue) * amount, alpha)
