package dev.flipworks.render

import kotlin.math.cos
import kotlin.math.sin

/** A unit quaternion as plain floats, built from the few rotations the scene needs. */
data class Rotation(val x: Float, val y: Float, val z: Float, val w: Float) {
    companion object {
        val NONE = Rotation(0f, 0f, 0f, 1f)

        fun yaw(yaw: Float) = Rotation(0f, sin(yaw / 2f), 0f, cos(yaw / 2f))

        /** About Z: how something rolling along X turns. */
        fun roll(angle: Float) = Rotation(0f, 0f, sin(angle / 2f), cos(angle / 2f))

        /** Turns [tilt] about X (end over end), then [yaw] about Y. */
        fun yawTilt(yaw: Float, tilt: Float): Rotation {
            val sy = sin(yaw / 2f)
            val cy = cos(yaw / 2f)
            val sx = sin(tilt / 2f)
            val cx = cos(tilt / 2f)
            return Rotation(cy * sx, cx * sy, -sy * sx, cy * cx)
        }

        /** Like [yawTilt], after first turning [spin] about the object's own long axis (local Y). */
        fun yawTiltSpin(yaw: Float, tilt: Float, spin: Float): Rotation {
            if (spin == 0f) return yawTilt(yaw, tilt)
            val q = yawTilt(yaw, tilt)
            val ss = sin(spin / 2f)
            val cs = cos(spin / 2f)
            return Rotation(q.x * cs - q.z * ss, q.w * ss + q.y * cs, q.x * ss + q.z * cs, q.w * cs - q.y * ss)
        }

        /** Faces +Z toward a viewer in direction (dx, dy, dz) from the object, staying upright. */
        fun facing(dx: Float, dy: Float, dz: Float): Rotation {
            val yaw = kotlin.math.atan2(dx, dz)
            val pitch = -kotlin.math.atan2(dy, kotlin.math.sqrt(dx * dx + dz * dz))
            // yaw about Y, then pitch about X
            val sy = sin(yaw / 2f)
            val cy = cos(yaw / 2f)
            val sx = sin(pitch / 2f)
            val cx = cos(pitch / 2f)
            return Rotation(cy * sx, cx * sy, -sy * sx, cy * cx)
        }
    }
}
