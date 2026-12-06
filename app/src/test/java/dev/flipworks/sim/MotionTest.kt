package dev.flipworks.sim

import kotlin.math.PI
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionTest {
    @Test
    fun flightEndsExactlyOnItsLandingSpotAndPose() {
        val from = Vec3(0.1f, Pose.SIDE.centerY, -0.2f)
        val to = Vec3(0.15f, Pose.UPRIGHT.centerY, -0.18f)
        val duration = Flight.airTime(2.1f, from.y, to.y)
        val tiltTo = Flight.spinTarget(HALF_PI, 0f, 1f)
        val f = Flight(from, to, duration, HALF_PI, tiltTo, delay = 0.2f)
        val end = f.position(f.total)
        assertEquals(to.x, end.x, 1e-5f)
        assertEquals(to.y, end.y, 1e-5f)
        assertEquals(to.z, end.z, 1e-5f)
        assertEquals(0f, f.tilt(f.total).mod(TAU).let { if (it > PI) it - TAU else it }, 1e-4f)
        assertEquals(from, f.position(0.1f))
        assertTrue("the hop rises above both ends", f.apex > from.y + 0.1f)
    }

    @Test
    fun airTimeMatchesTheThrow() {
        // Thrown up at 2 m/s and caught 0.05 m lower: t = (2 + sqrt(4 + 2·9.8·0.05)) / 9.8.
        assertEquals(0.4318f, Flight.airTime(2f, 0.065f, 0.015f), 1e-4f)
    }

    @Test
    fun spinsAtLeastHalfATurnTowardTheTarget() {
        val turn = TAU
        assertEquals(turn, Flight.spinTarget(0f, 0f, 1f), 1e-5f)
        assertEquals(-turn, Flight.spinTarget(0f, 0f, -1f), 1e-5f)
        assertEquals(HALF_PI + turn, Flight.spinTarget(0f, HALF_PI, 1f), 1e-5f)
        assertEquals(PI.toFloat(), Flight.spinTarget(0f, PI.toFloat(), 1f), 1e-5f)
        assertEquals(HALF_PI + 1.5f * PI.toFloat(), Flight.spinTarget(HALF_PI, 0f, 1f), 1e-5f)
        assertEquals(2f * turn, Flight.spinTarget(0f, 0f, 1f, extraTurns = 1), 1e-5f)
        for (from in listOf(0f, 1f, 2.5f, 4f)) for (dir in listOf(1f, -1f)) {
            val end = Flight.spinTarget(from, 0f, dir)
            assertTrue(abs(end - from) >= PI.toFloat() - 1e-4f)
            assertEquals(0f, abs(end).mod(TAU).let { minOf(it, TAU - it) }, 1e-4f)
        }
    }

    @Test
    fun wobbleSettlesWithinASecond() {
        assertEquals(0f, settleWobble(0f), 1e-6f)
        assertEquals(0f, settleWobble(0.6f), 1e-6f)
        assertTrue(abs(settleWobble(0.06f)) > 0.05f)
    }
}
