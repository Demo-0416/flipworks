package dev.flipworks.sim

/** The tabletop in table space: centered on the origin, [HALF_W] to each side and [HALF_D] deep. */
object Table {
    const val HALF_W = 0.9f
    const val HALF_D = 0.42f

    /** Bottles land at least this far inside the rim. */
    const val MARGIN = 0.05f

    /** Pinched or touching hands this close above the surface count as on the table. */
    const val TOUCH_HEIGHT = 0.12f

    fun clampX(x: Float) = x.coerceIn(-HALF_W + MARGIN, HALF_W - MARGIN)

    fun clampZ(z: Float) = z.coerceIn(-HALF_D + MARGIN, HALF_D - MARGIN)

    fun contains(x: Float, z: Float) = x in -HALF_W..HALF_W && z in -HALF_D..HALF_D
}

/** Who started a flip; only the player's own hand builds a combo. */
enum class Source { HAND, BOT, ABILITY }

class Bottle(val id: Int, val tier: Tier, var x: Float, var z: Float, var yaw: Float, var pose: Pose) {
    var motion: Motion? = null
    var t = 0f

    /** Seconds before this bottle can be flipped again. */
    var cooldown = 0f

    /** Seconds since the last landing, for the settle wobble. */
    var age = 10f

    /** Tilt at rest: [Pose.tilt] up to a whole turn, so a lying bottle keeps the side it fell on. */
    var restTilt = pose.tilt

    /** Turn about its own axis, left behind by the last roll. */
    var restSpin = 0f

    /** How many knocks led to the current hop; 0 for a flip the hand, a bot or an ability started. */
    var chain = 0

    var outcome = pose
    var source = Source.HAND

    /** The ability whose cast set this flight going, directly or down a chain; null otherwise. */
    var ability: Ability? = null
    var bonus = 1.0
    var double = false
    var rocket = false

    /** Gold finish: rain bottles always, others when a golden landing rolls. */
    var golden = false

    /** Rain bottles pay once and then shrink away over [fade] seconds. */
    var ephemeral = false
    var fade = 0f

    val airborne: Boolean
        get() = motion != null

    val flippable: Boolean
        get() = motion == null && !ephemeral && cooldown <= 0f

    fun center(): Vec3 = motion?.position(t) ?: Vec3(x, pose.centerY, z)

    /** Distance across the tabletop from where this bottle rests to ([px], [pz]). */
    fun distanceTo(px: Float, pz: Float): Float {
        val dx = x - px
        val dz = z - pz
        return kotlin.math.sqrt(dx * dx + dz * dz)
    }

    fun distanceTo(o: Bottle) = distanceTo(o.x, o.z)

    fun tilt(): Float = motion?.tilt(t) ?: (restTilt + if (pose == Pose.SIDE) 0f else settleWobble(age))

    fun heading(): Float = motion?.yaw(t) ?: yaw

    fun spin(): Float = motion?.spin(t) ?: restSpin

    val resting: Boolean
        get() = motion == null && !ephemeral
}

/** A helper bot: hovers over the table, picks a bottle, dives on it and flicks it into the air. */
class Bot(val id: Int, var pos: Vec3) {
    var target = -1
    var cooldown = 0f

    /** Progress of the dive, 0..1, or negative when not diving. */
    var dive = -1f
    var flicked = false

    companion object {
        const val HOVER_Y = 0.21f
        const val SPEED = 1.1f
        const val DIVE_SECONDS = 0.28f
    }
}

sealed class Event {
    class Flipped(val bottle: Bottle) : Event()

    class Landed(val bottle: Bottle, val pose: Pose, val payout: Double, val caps: Double, val combo: Int, val luckyGold: Boolean) : Event()

    class Spawned(val bottle: Bottle) : Event()

    class Cast(val ability: Ability) : Event()

    /** The last bottle an ability's cast set going has landed; [earned] is what they all paid. */
    class Payoff(val ability: Ability, val earned: Double) : Event()

    class Ended(val ability: Ability) : Event()

    class BotFlick(val bot: Bot) : Event()

    class Unlocked(val achievement: Achievement) : Event()

    class WentPublic(val shares: Int) : Event()

    data object Slam : Event()

    /** [bottle] was knocked into a hop by a neighbour, [chain] links down a chain. */
    class Knocked(val bottle: Bottle, val chain: Int) : Event()

    /** A soda fizzed and bounces again. */
    class Fizzed(val bottle: Bottle) : Event()

    /** A grape bottle started rolling. */
    class Rolled(val bottle: Bottle) : Event()

    /** A cola sprayed its neighbours from [at]. */
    class Gushed(val at: Vec3) : Event()

    /** A champagne cork flies from [from] to [target], arriving after [seconds]. */
    class Corked(val from: Vec3, val target: Bottle, val seconds: Float) : Event()

    /** A quantum bottle made [other] copy its landing. */
    class Entangled(val source: Bottle, val other: Bottle) : Event()

    /** The bowling ball hit [count] bottles at [at]. */
    class Strike(val at: Vec3, val count: Int) : Event()
}
