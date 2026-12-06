package dev.flipworks.render

import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.Vector4
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Builds one mesh from several solid parts, each colored by a cell of a palette texture. Every
 * instance of a batch costs a separate update, so a figure made of one mesh moves for a fraction
 * of what the same figure costs as one batch per part.
 */
class PartsMesh(private val paletteCells: Int) {
    private val positions = ArrayList<Vector3>()
    private val normals = ArrayList<Vector3>()
    private val tangents = ArrayList<Vector4>()
    private val uvs = ArrayList<Vector2>()
    private val indices = ArrayList<Int>()
    private var min = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE)
    private var max = floatArrayOf(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)

    /** An ellipsoid centered at ([cx], [cy], [cz]) with radii ([rx], [ry], [rz]), in palette [cell]. */
    fun ellipsoid(cx: Float, cy: Float, cz: Float, rx: Float, ry: Float, rz: Float, cell: Int, rings: Int = 10, segments: Int = 16) {
        val profile = (0..rings).map { i ->
            val a = PI.toFloat() * i / rings
            Vector2(sin(a), -cos(a))
        }
        revolve(profile, segments, cx, cy, cz, rx, ry, rz, cell)
    }

    /** A ring around +Y through ([cx], [cy], [cz]) with [radius], its tube [tube] thick. */
    fun torus(cx: Float, cy: Float, cz: Float, radius: Float, tube: Float, cell: Int, segments: Int = 24) {
        val profile = (0..8).map { i ->
            // Once around the tube, from its bottom up the outside: bottom to top first, as revolve expects.
            val a = -PI.toFloat() / 2f + 2f * PI.toFloat() * i / 8
            Vector2(radius + tube * cos(a), tube * sin(a))
        }
        revolve(profile, segments, cx, cy, cz, 1f, 1f, 1f, cell)
    }

    fun build(gpu: Gpu, name: String): MeshResource =
        gpu.mesh(
            MeshModel(positions, indices, normals, tangents, uvs),
            Vector3(min[0], min[1], min[2]),
            Vector3(max[0], max[1], max[2]),
            name,
        )

    /** Surface of revolution of [profile] (radius, y) around +Y, scaled per axis, then moved to the center. */
    private fun revolve(profile: List<Vector2>, segments: Int, cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float, cell: Int) {
        val base = positions.size
        val uv = Vector2((cell + 0.5f) / paletteCells, 0.5f)
        val n = profile.size
        for (i in 0 until n) {
            val p = profile[i]
            // Profile normal from the neighbouring points, outward in (radius, y).
            val a = profile[(i - 1).coerceAtLeast(0)]
            val b = profile[(i + 1).coerceAtMost(n - 1)]
            var nr = b.y - a.y
            var ny = -(b.x - a.x)
            val len = sqrt(nr * nr + ny * ny).coerceAtLeast(1e-6f)
            nr /= len
            ny /= len
            for (s in 0..segments) {
                val ang = s * 2f * PI.toFloat() / segments
                val c = cos(ang)
                val sn = sin(ang)
                val x = cx + c * p.x * sx
                val y = cy + p.y * sy
                val z = cz + sn * p.x * sz
                positions += Vector3(x, y, z)
                // Scaling a surface scales its normals by the inverse.
                val nx = c * nr / sx
                val nyy = ny / sy
                val nz = sn * nr / sz
                val nl = sqrt(nx * nx + nyy * nyy + nz * nz).coerceAtLeast(1e-6f)
                normals += Vector3(nx / nl, nyy / nl, nz / nl)
                tangents += Vector4(-sn, 0f, c, 1f)
                uvs += uv
                min[0] = minOf(min[0], x)
                min[1] = minOf(min[1], y)
                min[2] = minOf(min[2], z)
                max[0] = maxOf(max[0], x)
                max[1] = maxOf(max[1], y)
                max[2] = maxOf(max[2], z)
            }
        }
        val stride = segments + 1
        for (i in 0 until n - 1) {
            for (s in 0 until segments) {
                val a = base + i * stride + s
                val b = a + stride
                indices += listOf(a, b, a + 1, a + 1, b, b + 1)
            }
        }
    }
}
