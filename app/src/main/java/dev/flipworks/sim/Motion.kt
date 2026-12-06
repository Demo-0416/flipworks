package dev.flipworks.sim

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

const val GRAVITY = 9.8f
const val TAU = (2.0 * PI).toFloat()
const val HALF_PI = (PI / 2.0).toFloat()

/** Bottle dimensions. The bottle mesh is centered on its middle, so a resting center sits [Pose.centerY] above the tabletop. */
object BottleSize {
    const val HEIGHT = 0.13f
    const val RADIUS = 0.024f
}

/** How a bottle rests: standing, lying, or balanced on its cap. Tilt turns the bottle end over end. */
enum class Pose(val tilt: Float, val centerY: Float) {
    UPRIGHT(0f, BottleSize.HEIGHT / 2f),
    SIDE(HALF_PI, BottleSize.RADIUS),
    HEADSTAND(PI.toFloat(), BottleSize.HEIGHT / 2f),
}

/** A scripted path of the bottle's center, its end-over-end tilt and its heading, over [total] seconds. */
sealed interface Motion {
    val total: Float

    fun position(t: Float): Vec3

    fun tilt(t: Float): Float

    fun yaw(t: Float): Float

    /** Turn about the bottle's own long axis, which only rolling changes. */
    fun spin(t: Float): Float
}

/**
 * A ballistic hop from [from] to [to] that takes [duration] seconds after waiting [delay], while
 * the tilt turns evenly from [tiltFrom] to [tiltTo] and the heading from [yawFrom] to [yawTo]. The
 * landing pose is decided at launch and the spin is solved to arrive exactly at it.
 */
class Flight(
    val from: Vec3,
    val to: Vec3,
    val duration: Float,
    val tiltFrom: Float,
    val tiltTo: Float,
    val yawFrom: Float = 0f,
    val yawTo: Float = yawFrom,
    val delay: Float = 0f,
    private val spin: Float = 0f,
) : Motion {
    private val velocity = (to - from) * (1f / duration) + Vec3(0f, 0.5f * GRAVITY * duration, 0f)

    override val total = delay + duration

    override fun position(t: Float): Vec3 {
        val u = (t - delay).coerceIn(0f, duration)
        return from + velocity * u - Vec3(0f, 0.5f * GRAVITY * u * u, 0f)
    }

    override fun tilt(t: Float): Float = lerp(tiltFrom, tiltTo, progress(t))

    override fun yaw(t: Float): Float = lerp(yawFrom, yawTo, progress(t))

    override fun spin(t: Float): Float = spin

    private fun progress(t: Float) = ((t - delay) / duration).coerceIn(0f, 1f)

    val apex: Float
        get() = maxOf(from.y, position(delay + (velocity.y / GRAVITY).coerceIn(0f, duration)).y)

    companion object {
        /** Seconds until a body thrown up at [vy] from height [y0] comes down through [y1]. */
        fun airTime(vy: Float, y0: Float, y1: Float): Float = (vy + sqrt(vy * vy + 2f * GRAVITY * (y0 - y1))) / GRAVITY

        /**
         * The tilt to end on so the bottle shows [target] after turning at least half a turn in
         * direction [dir] (±1), plus [extraTurns] full turns.
         */
        fun spinTarget(from: Float, target: Float, dir: Float, extraTurns: Int = 0): Float {
            var delta = ((target - from) * dir).mod(TAU)
            if (delta < PI.toFloat()) delta += TAU
            delta += TAU * extraTurns
            return from + dir * delta
        }
    }
}

/**
 * A lying bottle rolling along the table from [from] to [to], slowing to a stop over [total]
 * seconds. It turns about its own axis by [spinPerMeter] radians for every meter it covers.
 */
class Roll(
    val from: Vec3,
    val to: Vec3,
    override val total: Float,
    private val restTilt: Float,
    private val heading: Float,
    private val spinFrom: Float,
    private val spinPerMeter: Float,
) : Motion {
    private val length = (to - from).length()

    private fun eased(t: Float): Float {
        val u = (t / total).coerceIn(0f, 1f)
        return 1f - (1f - u) * (1f - u)
    }

    override fun position(t: Float): Vec3 = lerp(from, to, eased(t))

    override fun tilt(t: Float) = restTilt

    override fun yaw(t: Float) = heading

    override fun spin(t: Float) = spinFrom + spinPerMeter * length * eased(t)
}

/**
 * Damped rocking after a bottle lands on its base or cap, in radians, [age] seconds after landing.
 * It stops once the swing is under half a degree, since every frame it runs is a renderer update.
 */
fun settleWobble(age: Float): Float = if (age > 0.5f) 0f else 0.22f * exp(-7f * age) * sin(26f * age)
