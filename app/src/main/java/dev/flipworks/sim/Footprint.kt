package dev.flipworks.sim

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Where a resting bottle covers the tabletop: a disc for one standing on its base or cap, and for
 * one lying down a capsule along its heading. Two bottles touch when their footprints do, which is
 * what keeps a lying bottle's neck from sinking into its neighbour.
 */
object Footprint {
    /** Half the length of the line a footprint is swept along. */
    fun half(b: Bottle): Float = if (b.pose == Pose.SIDE) BottleSize.HEIGHT / 2f - BottleSize.RADIUS else 0f

    /**
     * The clearance between [a]'s and [b]'s footprints, negative when they overlap. [away] receives
     * the unit direction across the table that moves [a] clear of [b].
     */
    fun gap(a: Bottle, b: Bottle, away: FloatArray): Float {
        val ha = half(a)
        val hb = half(b)
        val ax = sin(a.yaw) * ha
        val az = cos(a.yaw) * ha
        val bx = sin(b.yaw) * hb
        val bz = cos(b.yaw) * hb
        // Closest points of segments a.pos ± (ax, az) and b.pos ± (bx, bz), parameters in [-1, 1].
        val rx = a.x - b.x
        val rz = a.z - b.z
        val aa = ax * ax + az * az
        val bb = bx * bx + bz * bz
        val ab = ax * bx + az * bz
        val ar = ax * rx + az * rz
        val br = bx * rx + bz * rz
        var s = 0f
        var t = 0f
        if (aa > EPS && bb > EPS) {
            val denom = aa * bb - ab * ab
            s = if (denom > EPS) ((ab * br - ar * bb) / denom).coerceIn(-1f, 1f) else 0f
            t = (ab * s + br) / bb
            if (t < -1f || t > 1f) {
                t = t.coerceIn(-1f, 1f)
                s = ((ab * t - ar) / aa).coerceIn(-1f, 1f)
            }
        } else if (aa > EPS) {
            s = (-ar / aa).coerceIn(-1f, 1f)
        } else if (bb > EPS) {
            t = (br / bb).coerceIn(-1f, 1f)
        }
        var dx = rx + ax * s - bx * t
        var dz = rz + az * s - bz * t
        val d = sqrt(dx * dx + dz * dz)
        if (d > EPS) {
            dx /= d
            dz /= d
        } else {
            // Exactly on top of each other: any way out will do, so take the one across a's axis.
            dx = cos(a.yaw)
            dz = -sin(a.yaw)
        }
        away[0] = dx
        away[1] = dz
        return d - 2f * BottleSize.RADIUS
    }

    private const val EPS = 1e-8f
}
