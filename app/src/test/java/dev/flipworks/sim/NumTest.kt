package dev.flipworks.sim

import org.junit.Assert.assertEquals
import org.junit.Test

class NumTest {
    @Test
    fun shortensWithThreeSignificantDigits() {
        assertEquals("0", Num.short(0.0))
        assertEquals("7.5", Num.short(7.5))
        assertEquals("3", Num.short(3.0))
        assertEquals("42", Num.short(42.9))
        assertEquals("9,999", Num.short(9_999.0))
        assertEquals("12.3K", Num.short(12_345.0))
        assertEquals("123K", Num.short(123_456.0))
        assertEquals("4.56M", Num.short(4_560_000.0))
        assertEquals("1.00M", Num.short(999_999.0))
        assertEquals("7.89B", Num.short(7.89e9))
        assertEquals("1.20T", Num.short(1.2e12))
        assertEquals("3.40Qa", Num.short(3.4e15))
        assertEquals("-12.3K", Num.short(-12_345.0))
        assertEquals("$1.50M", Num.money(1.5e6))
    }

    @Test
    fun formatsClocks() {
        assertEquals("0:07", Num.clock(7.9))
        assertEquals("4:07", Num.clock(247.0))
        assertEquals("1:05:09", Num.clock(3909.0))
    }
}
