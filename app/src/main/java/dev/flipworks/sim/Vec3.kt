package dev.flipworks.sim

import kotlin.math.sqrt

/**
 * Immutable vector in meters, right-handed, +Y up. The simulation works in table space: the origin
 * is the center of the tabletop, +X to the player's right and +Z toward the player.
 */
data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)

    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)

    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)

    fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z

    fun length() = sqrt(dot(this))

    fun normalized(): Vec3 {
        val l = length()
        return if (l < EPSILON) ZERO else this * (1f / l)
    }

    fun withY(newY: Float) = Vec3(x, newY, z)

    companion object {
        const val EPSILON = 1e-6f
        val ZERO = Vec3(0f, 0f, 0f)
    }
}

fun distanceXZ(a: Vec3, b: Vec3): Float {
    val dx = a.x - b.x
    val dz = a.z - b.z
    return sqrt(dx * dx + dz * dz)
}

fun distance(a: Vec3, b: Vec3) = (a - b).length()

fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

fun lerp(a: Vec3, b: Vec3, t: Float) = Vec3(lerp(a.x, b.x, t), lerp(a.y, b.y, t), lerp(a.z, b.z, t))
