package dev.flipworks.render

import android.util.Log
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MeshIndexSizeType
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.MeshVertexAttribute
import com.pico.spatial.core.ecs.resource.MeshVertexAttributeType
import com.pico.spatial.core.ecs.resource.PrimitiveType
import com.pico.spatial.core.ecs.resource.RawMesh
import com.pico.spatial.core.ecs.resource.RawMeshBufferWriter
import com.pico.spatial.core.ecs.resource.RawMeshDescriptorBuilder
import com.pico.spatial.core.ecs.resource.RawMeshStreamAttribute
import com.pico.spatial.core.ecs.resource.RawMeshStreamLayout
import com.pico.spatial.core.math.Vector3
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Every flat effect on the table (shadows, rings, sparkles, dust and floating numbers) as quads
 * in one dynamic mesh. Their corners are worked out here and the whole vertex buffer goes over in
 * one call, so a frame of effects costs one renderer call however many there are; a quad can
 * also change its texture rectangle, so every glyph of a font is one kind.
 *
 * Each frame: [Kind.begin], [Kind.put] the visible quads, [Kind.end], then [send] once. Effects
 * are unlit, so the vertices carry a position, a uv and the white color the materials multiply by.
 */
class Quads(private val name: String, private val parent: Entity, private val gpu: Gpu) {
    private val kinds = ArrayList<Kind>()
    private var entity: Entity? = null
    private var mesh: MeshResource? = null
    /** The vertices as raw words, so a float and the color compare exactly. */
    private var data = IntArray(0)
    private var dirty = false
    private var grow = false

    /**
     * Quads in [material]. A [flat] one lies on the table facing up with the top of its texture
     * away from the player; any other faces +Z, like a sign.
     */
    inner class Kind internal constructor(internal val material: Material, private val flat: Boolean, internal var capacity: Int) {
        internal var base = 0
        internal var wanted = 0
        internal var used = 0
        internal var shown = 0

        fun begin() {
            if (entity == null) build(IntArray(kinds.size))
            used = 0
        }

        /** A quad centered at ([x], [y], [z]), [sx] wide and [sy] tall (or [sz] deep when flat), showing the texture between ([u0], [v0]) and ([u1], [v1]). */
        fun put(x: Float, y: Float, z: Float, rotation: Rotation = Rotation.NONE, sx: Float = 1f, sy: Float = sx, sz: Float = sx, u0: Float = 0f, v0: Float = 0f, u1: Float = 1f, v1: Float = 1f) {
            val i = used++
            if (i >= capacity) {
                wanted = maxOf(wanted, used)
                grow = true
                return
            }
            val qx = rotation.x
            val qy = rotation.y
            val qz = rotation.z
            val qw = rotation.w
            // The quad's right and up edges: the rotated X axis, and the rotated Y axis (or −Z when flat).
            val hx = sx / 2f
            val rx = (1f - 2f * (qy * qy + qz * qz)) * hx
            val ry = 2f * (qx * qy + qw * qz) * hx
            val rz = 2f * (qx * qz - qw * qy) * hx
            val ux: Float
            val uy: Float
            val uz: Float
            if (flat) {
                val hz = sz / 2f
                ux = -2f * (qx * qz + qw * qy) * hz
                uy = -2f * (qy * qz - qw * qx) * hz
                uz = -(1f - 2f * (qx * qx + qy * qy)) * hz
            } else {
                val hy = sy / 2f
                ux = 2f * (qx * qy - qw * qz) * hy
                uy = (1f - 2f * (qx * qx + qz * qz)) * hy
                uz = 2f * (qy * qz + qw * qx) * hy
            }
            var o = (base + i) * QUAD_WORDS
            o = corner(o, x - rx - ux, y - ry - uy, z - rz - uz, u0, v0)
            o = corner(o, x + rx - ux, y + ry - uy, z + rz - uz, u1, v0)
            o = corner(o, x + rx + ux, y + ry + uy, z + rz + uz, u1, v1)
            corner(o, x - rx + ux, y - ry + uy, z - rz + uz, u0, v1)
        }

        fun end() {
            val visible = minOf(used, capacity)
            if (visible < shown) {
                // A collapsed quad has no area, so nothing of it is drawn.
                data.fill(0, (base + visible) * QUAD_WORDS, (base + shown) * QUAD_WORDS)
                dirty = true
            }
            shown = visible
        }

        /** Begins, runs [block] and ends: for a kind drawn in one place. */
        fun fill(block: Kind.() -> Unit) {
            begin()
            block()
            end()
        }
    }

    fun kind(material: Material, flat: Boolean, capacity: Int): Kind {
        check(entity == null) { "kinds are fixed once the mesh is built" }
        return Kind(material, flat, capacity.coerceAtLeast(1)).also { kinds += it }
    }

    /** Sends the frame's vertices if any changed; builds the mesh again first when a kind ran out of room. */
    fun send() {
        if (grow) {
            grow = false
            val kept = IntArray(kinds.size) { kinds[it].shown }
            for ((m, k) in kinds.withIndex()) {
                if (k.wanted <= k.capacity) continue
                val to = maxOf(k.capacity * 2, k.wanted)
                Log.i(LOG_TAG, "quads $name kind $m grows ${k.capacity} -> $to")
                k.capacity = to
            }
            build(kept)
        }
        if (!dirty) return
        dirty = false
        mesh?.updateRawMeshVertexBuffer(0, writer(data))
        RendererCalls.count++
    }

    private fun corner(o: Int, x: Float, y: Float, z: Float, u: Float, v: Float): Int {
        val d = data
        val bx = x.toRawBits()
        val by = y.toRawBits()
        val bz = z.toRawBits()
        val bu = u.toRawBits()
        val bv = v.toRawBits()
        if (d[o] != bx || d[o + 1] != by || d[o + 2] != bz || d[o + 3] != bu || d[o + 4] != bv || d[o + 5] != Rig.WHITE) {
            d[o] = bx
            d[o + 1] = by
            d[o + 2] = bz
            d[o + 3] = bu
            d[o + 4] = bv
            d[o + 5] = Rig.WHITE
            dirty = true
        }
        return o + VERTEX_WORDS
    }

    /** Lays every kind out again; [kept] is how many quads of each already hold something to carry over. */
    private fun build(kept: IntArray) {
        val started = System.nanoTime()
        val before = data
        val oldBases = IntArray(kinds.size) { kinds[it].base }
        var quads = 0
        for (k in kinds) {
            k.base = quads
            quads += k.capacity
        }
        data = IntArray(quads * QUAD_WORDS)
        for ((m, k) in kinds.withIndex()) System.arraycopy(before, oldBases[m] * QUAD_WORDS, data, k.base * QUAD_WORDS, kept[m] * QUAD_WORDS)
        val indices = IntArray(quads * 6)
        for (q in 0 until quads) {
            val v = q * 4
            val o = q * 6
            indices[o] = v
            indices[o + 1] = v + 1
            indices[o + 2] = v + 2
            indices[o + 3] = v
            indices[o + 4] = v + 2
            indices[o + 5] = v + 3
        }
        val builder = RawMeshDescriptorBuilder()
        for ((m, k) in kinds.withIndex()) builder.addSubMesh(k.base * 6, k.capacity * 6, m, "${name}_$m", PrimitiveType.TRIANGLES)
        val descriptor =
            builder.use {
                it.streamLayout(RawMeshStreamLayout(0, 0, VERTEX_WORDS * 4))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.POSITION, MeshVertexAttributeType.FLOAT3, false, 0, 0))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.UV0, MeshVertexAttributeType.FLOAT2, false, 12, 0))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.COLOR, MeshVertexAttributeType.UBYTE4, true, 20, 0))
                    .vertexCount(quads * 4)
                    .indexCount(quads * 6)
                    .indexType(MeshIndexSizeType.UNSIGNED_INT)
                    .isDynamic(true)
                    .boundingBox(BOUNDS)
                    .build()
            }
        val raw = RawMesh.create(descriptor)
        raw.populateVertexBuffer(0, writer(data))
        raw.populateIndicesBuffer(
            object : RawMeshBufferWriter {
                override fun write(buffer: ByteBuffer): Boolean {
                    buffer.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().put(indices)
                    return true
                }
            },
        )
        val built = gpu.own(MeshResource.createWithRawMesh(raw, name))
        val next = Entity()
        next.setName(name)
        next.components.set(ModelComponent(built, kinds.map { it.material }.toTypedArray()))
        parent.addChild(next)
        entity?.let { parent.removeChild(it) }
        mesh?.let { gpu.release(it) }
        entity = next
        mesh = built
        dirty = false
        RendererCalls.count++
        Log.i(LOG_TAG, "quads $name built: $quads quads in ${(System.nanoTime() - started) / 1_000_000} ms")
    }

    private companion object {
        /** Position, uv and color. */
        const val VERTEX_WORDS = 6
        const val QUAD_WORDS = VERTEX_WORDS * 4

        /* Everything the table draws, from the floor to effects thrown high, the shelf and the recycler. */
        val BOUNDS = BoundingBox(Vector3(0f, 0.6f, -0.3f), Vector3(3f, 2.5f, 3f))

        fun writer(data: IntArray) =
            object : RawMeshBufferWriter {
                override fun write(buffer: ByteBuffer): Boolean {
                    buffer.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().put(data)
                    return true
                }
            }
    }
}
