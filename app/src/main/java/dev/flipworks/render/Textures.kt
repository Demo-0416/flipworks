package dev.flipworks.render

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withRotation
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Every picture in the game, painted at startup. Meshes put v = 0 at the bottom of a texture, so
 * painters that care about height convert with `row = size × (1 − v)`.
 */
object Textures {
    private const val SKIN = 256

    // ---------------------------------------------------------------- bottles

    /**
     * The wrap-around skin of one bottle tier: body, pattern, label, cap and a fake gloss streak
     * standing in for reflections the stage has no environment map for.
     */
    fun bottleSkin(style: BottleStyle, emblem: String, golden: Boolean): Bitmap {
        val bmp = createBitmap(SKIN, SKIN)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val w = SKIN.toFloat()
        fun row(v: Float) = w * (1f - v)
        val body = if (golden) GOLD else style.body.toInt()
        p.shader = LinearGradient(0f, row(1f), 0f, row(0f), shade(body, 1.12f), shade(body, 0.78f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, w, p)
        p.shader = null
        val random = Random(style.body.toInt())
        pattern(c, p, style, golden, random, ::row)
        style.label?.let { band ->
            val top = row(band.endInclusive)
            val bottom = row(band.start)
            p.color = if (golden) 0xFF5A3A10.toInt() else style.labelColor.toInt()
            c.drawRect(0f, top, w, bottom, p)
            p.color = if (golden) GOLD_LIGHT else style.accent.toInt()
            c.drawRect(0f, top, w, top + 3f, p)
            c.drawRect(0f, bottom - 3f, w, bottom, p)
            if (style.pattern == BottleStyle.Pattern.STRIPE) {
                p.color = withAlpha(style.accent.toInt(), 120)
                var x = 0f
                while (x < w) {
                    c.drawRect(x, top + 3f, x + 6f, bottom - 3f, p)
                    x += 18f
                }
            }
            for (u in floatArrayOf(0.25f, 0.75f)) emblem(c, emblem, u * w, (top + bottom) / 2f, (bottom - top) * 0.42f, if (golden) GOLD_LIGHT else contrast(style.labelColor.toInt()))
        }
        val capTop = 0f
        val capBottom = row(style.capFrom)
        val cap = if (golden) GOLD_LIGHT else style.cap.toInt()
        p.shader = LinearGradient(0f, capTop, 0f, capBottom, shade(cap, 1.1f), shade(cap, 0.85f), Shader.TileMode.CLAMP)
        c.drawRect(0f, capTop, w, capBottom, p)
        p.shader = null
        p.color = withAlpha(shade(cap, 0.6f), 160)
        var x = 0f
        while (x < w) {
            c.drawRect(x, capTop, x + 2f, capBottom, p)
            x += 8f
        }
        gloss(c, p, w)
        return bmp
    }

    private fun pattern(c: Canvas, p: Paint, style: BottleStyle, golden: Boolean, random: Random, row: (Float) -> Float) {
        val w = SKIN.toFloat()
        if (golden) {
            p.color = withAlpha(Color.WHITE, 150)
            repeat(40) { c.drawCircle(random.nextFloat() * w, random.nextFloat() * w, 1f + random.nextFloat() * 2.5f, p) }
            return
        }
        when (style.pattern) {
            BottleStyle.Pattern.PLAIN, BottleStyle.Pattern.STRIPE -> Unit
            BottleStyle.Pattern.RIDGES -> {
                p.color = withAlpha(shade(style.body.toInt(), 0.7f), 120)
                var y = 0f
                while (y < w) {
                    c.drawRect(0f, y, w, y + 4f, p)
                    y += 14f
                }
            }
            BottleStyle.Pattern.WAVE -> {
                p.style = Paint.Style.STROKE
                p.strokeWidth = 3f
                p.color = withAlpha(style.accent.toInt(), 110)
                for (v in floatArrayOf(0.1f, 0.6f, 0.68f)) {
                    val path = Path()
                    val y0 = row(v)
                    path.moveTo(0f, y0)
                    var x = 0f
                    while (x <= w) {
                        path.lineTo(x, y0 + sin(x / w * 4f * PI.toFloat()) * 6f)
                        x += 4f
                    }
                    c.drawPath(path, p)
                }
                p.style = Paint.Style.FILL
            }
            BottleStyle.Pattern.DOTS -> {
                p.color = withAlpha(shade(style.body.toInt(), 1.5f), 110)
                repeat(70) { c.drawCircle(random.nextFloat() * w, row(0.05f + random.nextFloat() * 0.6f), 2f + random.nextFloat() * 4f, p) }
            }
            BottleStyle.Pattern.FOIL -> {
                p.color = withAlpha(style.accent.toInt(), 90)
                c.drawRect(0f, row(0.06f), w, row(0.04f), p)
            }
            BottleStyle.Pattern.NEBULA -> {
                val colors = intArrayOf(0xFFFF5FC8.toInt(), 0xFF63E6FF.toInt(), 0xFF9A6BFF.toInt(), 0xFFFFB86B.toInt())
                repeat(9) { i ->
                    val cx = random.nextFloat() * w
                    val cy = row(0.08f + random.nextFloat() * 0.72f)
                    val r = 22f + random.nextFloat() * 36f
                    p.shader = RadialGradient(cx, cy, r, withAlpha(colors[i % colors.size], 170), Color.TRANSPARENT, Shader.TileMode.CLAMP)
                    c.drawCircle(cx, cy, r, p)
                    // Repeat across the seam so the cloud wraps without a cut.
                    c.drawCircle(cx - w, cy, r, p)
                    c.drawCircle(cx + w, cy, r, p)
                }
                p.shader = null
                p.color = Color.WHITE
                repeat(60) { c.drawCircle(random.nextFloat() * w, row(random.nextFloat() * 0.84f), 0.8f + random.nextFloat() * 1.6f, p) }
            }
            BottleStyle.Pattern.CIRCUIT -> {
                p.color = withAlpha(style.accent.toInt(), 220)
                p.strokeWidth = 3f
                repeat(14) {
                    var x = random.nextFloat() * w
                    var y = row(0.05f + random.nextFloat() * 0.6f)
                    repeat(4) { step ->
                        val len = 12f + random.nextFloat() * 30f
                        val nx = if (step % 2 == 0) x + len else x
                        val ny = if (step % 2 == 0) y else y - len * 0.6f
                        c.drawLine(x, y, nx, ny, p)
                        x = nx
                        y = ny
                    }
                    c.drawCircle(x, y, 4f, p)
                }
            }
        }
    }

    private fun emblem(c: Canvas, text: String, cx: Float, cy: Float, r: Float, color: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.style = Paint.Style.STROKE
        p.strokeWidth = r * 0.12f
        p.color = color
        c.drawCircle(cx, cy, r, p)
        p.style = Paint.Style.FILL
        p.typeface = Typeface.DEFAULT_BOLD
        p.textAlign = Paint.Align.CENTER
        p.textSize = r * 1.25f
        c.drawText(text, cx, cy + r * 0.44f, p)
    }

    private fun gloss(c: Canvas, p: Paint, w: Float) {
        for (u in floatArrayOf(0.08f, 0.58f)) {
            val x0 = u * w
            p.shader = LinearGradient(x0, 0f, x0 + w * 0.08f, 0f, intArrayOf(Color.TRANSPARENT, withAlpha(Color.WHITE, 110), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
            c.drawRect(x0, 0f, x0 + w * 0.08f, w, p)
        }
        p.shader = null
    }

    // ---------------------------------------------------------------- room and table

    /** Oak planks running along the table, for a texture repeated twice across it. */
    fun tabletop(): Bitmap = planks(512, 4, 0xFFB98552.toInt(), 0.10f, seed = 3, stagger = false)

    fun floor(): Bitmap = planks(512, 8, 0xFF6B4329.toInt(), 0.16f, seed = 9, stagger = true)

    private fun planks(size: Int, count: Int, base: Int, spread: Float, seed: Int, stagger: Boolean): Bitmap {
        val bmp = createBitmap(size, size)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val random = Random(seed)
        val h = size / count.toFloat()
        for (i in 0 until count) {
            val tone = shade(base, 1f + (random.nextFloat() - 0.5f) * 2f * spread)
            val y = i * h
            p.color = tone
            c.drawRect(0f, y, size.toFloat(), y + h, p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = 1.5f
            repeat(7) {
                p.color = withAlpha(shade(tone, 0.72f), 70 + random.nextInt(60))
                val gy = y + random.nextFloat() * h
                val path = Path()
                path.moveTo(0f, gy)
                var x = 0f
                val phase = random.nextFloat() * 6f
                val amp = 1f + random.nextFloat() * 3f
                while (x <= size) {
                    path.lineTo(x, gy + sin(x / size * 6f * PI.toFloat() + phase) * amp)
                    x += 8f
                }
                c.drawPath(path, p)
            }
            if (random.nextFloat() < 0.6f) {
                p.style = Paint.Style.FILL
                p.color = withAlpha(shade(tone, 0.55f), 120)
                val knot = random.nextFloat() * size
                c.drawOval(RectF(knot, y + h * 0.3f, knot + 10f + random.nextFloat() * 10f, y + h * 0.6f), p)
            }
            p.style = Paint.Style.FILL
            p.color = withAlpha(Color.BLACK, 120)
            c.drawRect(0f, y, size.toFloat(), y + 2f, p)
            if (stagger) {
                val joint = (random.nextFloat() * size)
                c.drawRect(joint, y, joint + 2f, y + h, p)
            }
        }
        return bmp
    }

    fun wallpaper(): Bitmap {
        val size = 256
        val bmp = createBitmap(size, size)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawColor(0xFF1E3A40.toInt())
        p.color = 0xFF234850.toInt()
        c.drawRect(0f, 0f, 40f, size.toFloat(), p)
        c.drawRect(128f, 0f, 168f, size.toFloat(), p)
        p.color = withAlpha(0xFFE8C77A.toInt(), 70)
        for ((x, y) in listOf(84f to 64f, 212f to 192f)) {
            val path = Path()
            path.moveTo(x, y - 14f)
            path.lineTo(x + 9f, y)
            path.lineTo(x, y + 14f)
            path.lineTo(x - 9f, y)
            path.close()
            c.drawPath(path, p)
        }
        return bmp
    }

    /** Wainscot below the wallpaper: dark paneling. */
    fun paneling(): Bitmap {
        val size = 256
        val bmp = createBitmap(size, size)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawColor(0xFF3B2618.toInt())
        p.style = Paint.Style.STROKE
        p.strokeWidth = 6f
        p.color = 0xFF2A1A10.toInt()
        c.drawRect(24f, 24f, 232f, 232f, p)
        p.strokeWidth = 2f
        p.color = 0xFF5A3C26.toInt()
        c.drawRect(30f, 30f, 226f, 226f, p)
        return bmp
    }

    fun rug(): Bitmap {
        val size = 512
        val bmp = createBitmap(size, size)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawColor(0xFF8E2F2A.toInt())
        p.style = Paint.Style.STROKE
        val rings = intArrayOf(0xFFE9C07A.toInt(), 0xFF2E5C5A.toInt(), 0xFFE9C07A.toInt(), 0xFF5E1E1C.toInt())
        for ((i, color) in rings.withIndex()) {
            p.color = color
            p.strokeWidth = 14f
            val inset = 24f + i * 26f
            c.drawRect(inset, inset, size - inset, size - inset, p)
        }
        p.style = Paint.Style.FILL
        p.color = 0xFFE9C07A.toInt()
        val path = Path()
        val m = size / 2f
        path.moveTo(m, m - 90f)
        path.lineTo(m + 90f, m)
        path.lineTo(m, m + 90f)
        path.lineTo(m - 90f, m)
        path.close()
        c.drawPath(path, p)
        p.color = 0xFF2E5C5A.toInt()
        c.drawCircle(m, m, 40f, p)
        return bmp
    }

    /** The shop sign over the shelf, glowing on transparent. */
    fun neonSign(): Bitmap {
        val bmp = createBitmap(1024, 320)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.typeface = Typeface.DEFAULT_BOLD
        p.textAlign = Paint.Align.CENTER
        fun glow(text: String, y: Float, size: Float, color: Int) {
            p.textSize = size
            p.color = color
            p.maskFilter = BlurMaskFilter(size * 0.18f, BlurMaskFilter.Blur.NORMAL)
            c.drawText(text, 512f, y, p)
            p.maskFilter = null
            p.color = shade(color, 1.6f)
            c.drawText(text, 512f, y, p)
        }
        glow("翻瓶工坊", 190f, 160f, 0xFFFF4FA8.toInt())
        glow("F L I P W O R K S", 280f, 56f, 0xFF4FE3FF.toInt())
        return bmp
    }

    /** A window onto a night city: the room is a workshop above the street. */
    fun window(): Bitmap {
        val w = 512
        val h = 384
        val bmp = createBitmap(w, h)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), 0xFF0B1030.toInt(), 0xFF3A2150.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = null
        val random = Random(5)
        p.color = Color.WHITE
        repeat(70) { c.drawCircle(random.nextFloat() * w, random.nextFloat() * h * 0.5f, 0.7f + random.nextFloat() * 1.3f, p) }
        p.color = 0xFFF3E9C6.toInt()
        c.drawCircle(400f, 70f, 26f, p)
        var x = -10f
        while (x < w) {
            val bw = 30f + random.nextFloat() * 50f
            val top = h * (0.35f + random.nextFloat() * 0.35f)
            p.color = 0xFF141428.toInt()
            c.drawRect(x, top, x + bw, h.toFloat(), p)
            var wy = top + 8f
            while (wy < h - 6f) {
                var wx = x + 5f
                while (wx < x + bw - 8f) {
                    if (random.nextFloat() < 0.35f) {
                        p.color = if (random.nextBoolean()) 0xFFFFD27A.toInt() else 0xFF9AD8FF.toInt()
                        c.drawRect(wx, wy, wx + 5f, wy + 7f, p)
                    }
                    wx += 10f
                }
                wy += 14f
            }
            x += bw + 2f
        }
        p.color = 0xFF2B1B12.toInt()
        p.style = Paint.Style.STROKE
        p.strokeWidth = 22f
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.strokeWidth = 10f
        c.drawLine(w / 2f, 0f, w / 2f, h.toFloat(), p)
        c.drawLine(0f, h / 2f, w.toFloat(), h / 2f, p)
        return bmp
    }

    /** A poster on the side wall with the house rules. */
    fun poster(): Bitmap {
        val w = 384
        val h = 512
        val bmp = createBitmap(w, h)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawColor(0xFFF2E3C4.toInt())
        p.color = 0xFFE0533C.toInt()
        c.drawRect(0f, 0f, w.toFloat(), 120f, p)
        p.color = Color.WHITE
        p.typeface = Typeface.DEFAULT_BOLD
        p.textAlign = Paint.Align.CENTER
        p.textSize = 64f
        c.drawText("立住就是胜利", w / 2f, 86f, p)
        p.color = 0xFF2E5C5A.toInt()
        // A bottle mid-flip with motion arcs.
        val cx = w / 2f
        val cy = 290f
        c.withRotation(-30f, cx, cy) {
            drawRoundRect(RectF(cx - 34f, cy - 90f, cx + 34f, cy + 90f), 24f, 24f, p)
            drawRect(cx - 16f, cy - 130f, cx + 16f, cy - 86f, p)
        }
        p.style = Paint.Style.STROKE
        p.strokeWidth = 8f
        p.color = 0xFFE0533C.toInt()
        c.drawArc(RectF(cx - 150f, cy - 150f, cx + 150f, cy + 150f), 200f, 80f, false, p)
        c.drawArc(RectF(cx - 150f, cy - 150f, cx + 150f, cy + 150f), 20f, 80f, false, p)
        p.style = Paint.Style.FILL
        p.color = 0xFF3B2618.toInt()
        p.textSize = 34f
        c.drawText("一、手腕要稳", w / 2f, 440f, p)
        c.drawText("二、落桌要轻", w / 2f, 484f, p)
        return bmp
    }

    /** Front face of the cap recycler. */
    fun recycler(): Bitmap {
        val size = 256
        val bmp = createBitmap(size, size)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawColor(0xFF3E5A66.toInt())
        p.color = 0xFFF2C230.toInt()
        c.drawRect(0f, 200f, size.toFloat(), 256f, p)
        p.color = 0xFF222222.toInt()
        var x = -40f
        while (x < size) {
            val path = Path()
            path.moveTo(x, 256f)
            path.lineTo(x + 28f, 200f)
            path.lineTo(x + 52f, 200f)
            path.lineTo(x + 24f, 256f)
            path.close()
            c.drawPath(path, p)
            x += 48f
        }
        p.color = 0xFF1B2A30.toInt()
        c.drawCircle(128f, 104f, 62f, p)
        p.color = 0xFF63E6FF.toInt()
        c.drawCircle(128f, 104f, 50f, p)
        p.color = 0xFF1B2A30.toInt()
        c.drawCircle(128f, 104f, 22f, p)
        p.color = Color.WHITE
        p.typeface = Typeface.DEFAULT_BOLD
        p.textAlign = Paint.Align.CENTER
        p.textSize = 34f
        c.drawText("瓶盖回收", 128f, 192f, p)
        return bmp
    }

    // ---------------------------------------------------------------- effects

    /** A soft-edged annulus for shock waves and the whirlwind; white, tinted by material. */
    fun glowRing(): Bitmap {
        val size = 256
        val bmp = createBitmap(size, size)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val m = size / 2f
        p.shader = RadialGradient(m, m, m, intArrayOf(Color.TRANSPARENT, withAlpha(Color.WHITE, 40), withAlpha(Color.WHITE, 90), Color.WHITE, Color.TRANSPARENT), floatArrayOf(0f, 0.6f, 0.86f, 0.93f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(m, m, m, p)
        return bmp
    }

    /**
     * The player's ring in [color]: a bright band with a dark outline and a faint fill, so it
     * reads on light wood as well as on dark bottles.
     */
    /** One flat [cell]-pixel square per color, left to right, for meshes colored by UV. */
    fun palette(colors: IntArray, cell: Int = 16): Bitmap {
        val bmp = createBitmap(cell * colors.size, cell)
        val c = Canvas(bmp)
        val p = Paint()
        for ((i, color) in colors.withIndex()) {
            p.color = color
            c.drawRect(i * cell.toFloat(), 0f, (i + 1) * cell.toFloat(), cell.toFloat(), p)
        }
        return bmp
    }

    fun ring(color: Int): Bitmap {
        val size = 256
        val bmp = createBitmap(size, size)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val m = size / 2f
        p.color = withAlpha(color, 50)
        c.drawCircle(m, m, m * 0.88f, p)
        p.style = Paint.Style.STROKE
        p.color = withAlpha(Color.BLACK, 150)
        p.strokeWidth = m * 0.16f
        c.drawCircle(m, m, m * 0.9f, p)
        p.color = color
        p.strokeWidth = m * 0.09f
        c.drawCircle(m, m, m * 0.9f, p)
        p.strokeWidth = 4f
        for (k in 0 until 12) {
            val a = k * PI.toFloat() / 6f
            c.drawLine(m + cos(a) * m * 0.66f, m + sin(a) * m * 0.66f, m + cos(a) * m * 0.76f, m + sin(a) * m * 0.76f, p)
        }
        return bmp
    }

    fun shadow(): Bitmap {
        val size = 128
        val bmp = createBitmap(size, size)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val m = size / 2f
        p.shader = RadialGradient(m, m, m, intArrayOf(withAlpha(Color.BLACK, 150), withAlpha(Color.BLACK, 90), Color.TRANSPARENT), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(m, m, m, p)
        return bmp
    }

    fun sparkle(): Bitmap {
        val size = 128
        val bmp = createBitmap(size, size)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val m = size / 2f
        p.shader = RadialGradient(m, m, m * 0.5f, withAlpha(Color.WHITE, 200), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawCircle(m, m, m * 0.5f, p)
        p.shader = null
        p.color = Color.WHITE
        val path = Path()
        path.moveTo(m, 2f)
        path.quadTo(m + 6f, m - 6f, size - 2f, m)
        path.quadTo(m + 6f, m + 6f, m, size - 2f)
        path.quadTo(m - 6f, m + 6f, 2f, m)
        path.quadTo(m - 6f, m - 6f, m, 2f)
        c.drawPath(path, p)
        return bmp
    }

    /** A soft round puff for dust and flames. */
    fun puff(): Bitmap {
        val size = 64
        val bmp = createBitmap(size, size)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val m = size / 2f
        p.shader = RadialGradient(m, m, m, intArrayOf(Color.WHITE, withAlpha(Color.WHITE, 140), Color.TRANSPARENT), floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(m, m, m, p)
        return bmp
    }

    // ---------------------------------------------------------------- floating numbers

    /** Characters a payout popup can show; [CAP_GLYPH] stands for a bottle cap. */
    const val GLYPHS = "0123456789.,+\$×KMBTQaiSxpOcNoD!"
    const val CAP_GLYPH = '◎'
    const val GLYPH_W = 64
    const val GLYPH_H = 128
    const val GLYPH_COLUMNS = 16

    /** Index of [ch] in the glyph atlas, or −1. */
    fun glyphIndex(ch: Char): Int = if (ch == CAP_GLYPH) GLYPHS.length else GLYPHS.indexOf(ch)

    val glyphCount: Int
        get() = GLYPHS.length + 1

    /**
     * White glyphs with a dark outline in 64×128 cells, row-major from the top-left. [advances]
     * receives each glyph's width as a fraction of the cell.
     */
    fun glyphAtlas(advances: FloatArray): Bitmap {
        val rows = (glyphCount + GLYPH_COLUMNS - 1) / GLYPH_COLUMNS
        val bmp = createBitmap(GLYPH_W * GLYPH_COLUMNS, GLYPH_H * rows)
        val c = Canvas(bmp)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT_BOLD
            textSize = 96f
            textAlign = Paint.Align.CENTER
            color = Color.WHITE
        }
        val outline = Paint(fill).apply {
            style = Paint.Style.STROKE
            strokeWidth = 12f
            strokeJoin = Paint.Join.ROUND
            color = 0xFF2A1A0A.toInt()
        }
        for (i in 0 until glyphCount) {
            val cx = (i % GLYPH_COLUMNS) * GLYPH_W + GLYPH_W / 2f
            val top = (i / GLYPH_COLUMNS) * GLYPH_H.toFloat()
            if (i == GLYPHS.length) {
                val cy = top + GLYPH_H * 0.55f
                c.drawCircle(cx, cy, 24f, outline)
                c.drawCircle(cx, cy, 24f, fill)
                c.drawCircle(cx, cy, 12f, outline)
                advances[i] = 0.9f
                continue
            }
            val text = GLYPHS[i].toString()
            val baseline = top + GLYPH_H * 0.78f
            c.drawText(text, cx, baseline, outline)
            c.drawText(text, cx, baseline, fill)
            advances[i] = ((fill.measureText(text) + 10f) / GLYPH_W).coerceIn(0.3f, 1f)
        }
        return bmp
    }

    // ---------------------------------------------------------------- color

    private val GOLD = 0xFFE8B930.toInt()
    private val GOLD_LIGHT = 0xFFFFE28A.toInt()

    fun shade(color: Int, k: Float): Int {
        fun ch(v: Int) = (v * k).toInt().coerceIn(0, 255)
        return Color.argb(Color.alpha(color), ch(Color.red(color)), ch(Color.green(color)), ch(Color.blue(color)))
    }

    fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)

    private fun contrast(color: Int): Int {
        val luma = 0.3f * Color.red(color) + 0.59f * Color.green(color) + 0.11f * Color.blue(color)
        return if (luma > 140f) 0xFF2A2A2A.toInt() else Color.WHITE
    }
}
