package dev.flipworks.sim

import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/**
 * Short number strings for money and caps: 7.5, 9,999, 12.3K, 4.56M, 7.89B, 1.20T, 3.40Qa. Three
 * significant digits keep the HUD from jittering as income ticks up.
 */
object Num {
    private val SUFFIX = arrayOf("", "K", "M", "B", "T", "Qa", "Qi", "Sx", "Sp", "Oc", "No", "Dc")

    fun short(v: Double): String {
        if (v.isNaN()) return "0"
        if (v.isInfinite()) return "∞"
        val a = abs(v)
        if (a < 10.0) return trim(String.format(Locale.US, "%.1f", v))
        if (a < 10_000.0) return String.format(Locale.US, "%,d", floor(v).toLong())
        var group = (floor(log10(a)) / 3).toInt().coerceAtMost(SUFFIX.size - 1)
        var scaled = v / 10.0.pow(group * 3)
        if (abs(scaled) >= 999.5 && group < SUFFIX.size - 1) {
            group++
            scaled /= 1000.0
        }
        val digits =
            when {
                abs(scaled) >= 100.0 -> "%.0f"
                abs(scaled) >= 10.0 -> "%.1f"
                else -> "%.2f"
            }
        return String.format(Locale.US, digits, scaled) + SUFFIX[group]
    }

    fun money(v: Double) = "$" + short(v)

    /** Whole seconds as "1:05:09" or "4:07". */
    fun clock(seconds: Double): String {
        val s = seconds.toLong().coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val r = s % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, r) else String.format(Locale.US, "%d:%02d", m, r)
    }

    private fun trim(text: String) = if (text.endsWith(".0")) text.dropLast(2) else text
}
