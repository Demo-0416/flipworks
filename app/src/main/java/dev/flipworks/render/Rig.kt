package dev.flipworks.render

import android.util.Log
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.SkeletonPoseComponent
import com.pico.spatial.core.ecs.animation.Skeleton
import com.pico.spatial.core.ecs.animation.SkeletonJoint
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
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Transform
import com.pico.spatial.core.math.Vector3
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Every solid figure on the table in one skinned mesh. Each copy of a bottle, bot or cap is bound
 * wholly to a joint of its own, so one pose call a frame moves all of them and the GPU does the
 * vertex work. Every SDK call hops to the engine's schedule thread and waits there, and that wait
 * is most of what a call costs: one pose for a few hundred joints costs about what a dozen
 * single-instance updates did.
 *
 * Each frame: [Kind.begin], [Kind.put] the visible copies in a stable order, [Kind.end], then
 * [send] once. A kind that runs out of copies grows, which rebuilds the mesh; that is rare enough
 * to be a hitch nobody meets twice in a run.
 */
class Rig(private val name: String, private val parent: Entity, private val gpu: Gpu) {
    private val kinds = ArrayList<Kind>()
    private var entity: Entity? = null
    private var mesh: MeshResource? = null
    private var pose: SkeletonPoseComponent? = null
    private var joints = ArrayList<Transform>()
    private var dirty = false
    private var grow = false

    /** One mesh and material, with room for [capacity] copies. */
    inner class Kind internal constructor(internal val template: Template, internal val material: Material, internal var capacity: Int) {
        internal var base = 0
        internal var wanted = 0
        private var used = 0
        private var shown = 0
        private var last = FloatArray(capacity * 10) { Float.NaN }

        fun begin() {
            if (entity == null) build(IntArray(kinds.size))
            used = 0
        }

        fun put(x: Float, y: Float, z: Float, rotation: Rotation = Rotation.NONE, sx: Float = 1f, sy: Float = sx, sz: Float = sx) {
            val i = used++
            if (i >= capacity) {
                wanted = maxOf(wanted, used)
                grow = true
                return
            }
            val l = i * 10
            val s = last
            if (
                near(s[l], x, MOVE) && near(s[l + 1], y, MOVE) && near(s[l + 2], z, MOVE) &&
                    near(s[l + 3], rotation.x, TURN) && near(s[l + 4], rotation.y, TURN) && near(s[l + 5], rotation.z, TURN) && near(s[l + 6], rotation.w, TURN) &&
                    near(s[l + 7], sx, GROW) && near(s[l + 8], sy, GROW) && near(s[l + 9], sz, GROW)
            ) {
                return
            }
            s[l] = x
            s[l + 1] = y
            s[l + 2] = z
            s[l + 3] = rotation.x
            s[l + 4] = rotation.y
            s[l + 5] = rotation.z
            s[l + 6] = rotation.w
            s[l + 7] = sx
            s[l + 8] = sy
            s[l + 9] = sz
            joints[1 + base + i] = Transform(Vector3(x, y, z), Quat(rotation.x, rotation.y, rotation.z, rotation.w), Vector3(sx, sy, sz))
            dirty = true
        }

        fun end() {
            val visible = minOf(used, capacity)
            for (i in visible until shown) {
                joints[1 + base + i] = HIDDEN
                last[i * 10] = Float.NaN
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

        /** Makes room for [copies] ahead of need; past the first build that costs a rebuild, so only ask on a rare change. */
        fun reserve(copies: Int) {
            if (copies <= capacity) return
            if (entity == null) {
                resize(copies)
            } else {
                wanted = maxOf(wanted, copies)
                grow = true
            }
        }

        internal fun resize(to: Int) {
            last = last.copyOf(to * 10).also { it.fill(Float.NaN, capacity * 10, to * 10) }
            capacity = to
        }
    }

    fun kind(template: MeshResource, material: Material, capacity: Int): Kind {
        check(entity == null) { "kinds are fixed once the rig is built" }
        val shared = kinds.firstOrNull { it.template.source === template }?.template ?: Template(template)
        return Kind(shared, material, capacity).also { kinds += it }
    }

    /** Sends the frame's pose if anything moved; builds the mesh first, or again when a kind ran out of room. */
    fun send() {
        if (grow) {
            grow = false
            val kept = IntArray(kinds.size) { kinds[it].capacity }
            for ((m, k) in kinds.withIndex()) {
                if (k.wanted <= k.capacity) continue
                val to = maxOf(k.capacity * 2, k.wanted, 4)
                Log.i(LOG_TAG, "rig $name kind $m grows ${k.capacity} -> $to")
                k.resize(to)
            }
            build(kept)
        }
        if (!dirty) return
        dirty = false
        pose?.setJointTransforms(joints)
        RendererCalls.count++
        entity?.let { if (!it.selfEnabled) it.enabled = true }
    }

    /** Lays every kind out again; [kept] is how many copies of each already have a pose to carry over. */
    private fun build(kept: IntArray) {
        val started = System.nanoTime()
        val before = joints
        val oldBases = IntArray(kinds.size) { kinds[it].base }
        var copies = 0
        var vertices = 0
        var indices = 0
        for (k in kinds) {
            k.base = copies
            copies += k.capacity
            vertices += k.capacity * k.template.vertexCount
            indices += k.capacity * k.template.indices.size
        }
        val vertexData = IntArray(vertices * WORDS)
        val indexData = IntArray(indices)
        val builder = RawMeshDescriptorBuilder()
        var v = 0
        var x = 0
        for ((m, k) in kinds.withIndex()) {
            val t = k.template
            val start = x
            for (copy in 0 until k.capacity) {
                val joint = 1 + k.base + copy
                val first = v
                for (i in 0 until t.vertexCount) {
                    System.arraycopy(t.record, i * TEMPLATE_WORDS, vertexData, v * WORDS, TEMPLATE_WORDS)
                    val o = v * WORDS + TEMPLATE_WORDS
                    // Joint indices as four little-endian unsigned shorts (joint, 0, 0, 0), weights (1, 0, 0, 0).
                    vertexData[o] = joint
                    vertexData[o + 1] = 0
                    vertexData[o + 2] = ONE
                    v++
                }
                for (i in t.indices) indexData[x++] = first + i
            }
            // An empty sub-mesh makes the whole descriptor invalid.
            if (x > start) builder.addSubMesh(start, x - start, m, "${name}_$m", PrimitiveType.TRIANGLES)
        }
        val descriptor =
            builder.use {
                it.streamLayout(RawMeshStreamLayout(0, 0, WORDS * 4))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.POSITION, MeshVertexAttributeType.FLOAT3, false, 0, 0))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.NORMAL, MeshVertexAttributeType.FLOAT3, false, 12, 0))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.TANGENT, MeshVertexAttributeType.FLOAT4, false, 24, 0))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.UV0, MeshVertexAttributeType.FLOAT2, false, 40, 0))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.COLOR, MeshVertexAttributeType.UBYTE4, true, 48, 0))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.JOINT_INDICES, MeshVertexAttributeType.USHORT4, false, 52, 0))
                    .streamAttribute(RawMeshStreamAttribute(MeshVertexAttribute.JOINT_WEIGHTS, MeshVertexAttributeType.FLOAT4, false, 60, 0))
                    .vertexCount(vertices)
                    .indexCount(indices)
                    .indexType(MeshIndexSizeType.UNSIGNED_INT)
                    .bones(copies + 1)
                    .boundingBox(BOUNDS)
                    .build()
            }
        val raw = RawMesh.create(descriptor)
        raw.populateVertexBuffer(0, ints(vertexData))
        raw.populateIndicesBuffer(ints(indexData))
        // The platform takes exactly one root joint, so the copies hang from an unmoving joint 0.
        raw.setSkeleton(Skeleton(List(copies + 1) { SkeletonJoint("j$it", it, if (it == 0) -1 else 0) }))
        val built = gpu.own(MeshResource.createWithRawMesh(raw, name))
        val next = Entity()
        next.setName(name)
        next.components.set(ModelComponent(built, kinds.map { it.material }.toTypedArray()))
        val nextPose = SkeletonPoseComponent()
        next.components.set(nextPose)
        // Shown only once its first pose is in, so the copies never flash at their bind pose.
        next.enabled = false
        parent.addChild(next)
        entity?.let { parent.removeChild(it) }
        mesh?.let { gpu.release(it) }
        entity = next
        mesh = built
        pose = nextPose
        joints = ArrayList<Transform>(copies + 1).apply {
            add(ROOT)
            repeat(copies) { add(HIDDEN) }
        }
        // Copies keep their places across a rebuild, so growing one kind leaves the rest where they were.
        for ((m, k) in kinds.withIndex()) {
            for (i in 0 until kept[m]) joints[1 + k.base + i] = before[1 + oldBases[m] + i]
        }
        dirty = true
        RendererCalls.count++
        Log.i(LOG_TAG, "rig $name built: $copies copies, $vertices vertices in ${(System.nanoTime() - started) / 1_000_000} ms")
    }

    /** A template mesh read back once and packed into this rig's vertex record. */
    internal class Template(val source: MeshResource) {
        val vertexCount: Int
        val record: IntArray
        val indices: IntArray

        init {
            val positions = checkNotNull(source.getPositions())
            vertexCount = positions.size / 3
            val normals = if (source.hasNormals()) checkNotNull(source.getNormals()) else FloatArray(vertexCount * 3) { if (it % 3 == 1) 1f else 0f }
            val tangents = if (source.hasTangents()) checkNotNull(source.getTangents()) else FloatArray(vertexCount * 4) { if (it % 4 == 0 || it % 4 == 3) 1f else 0f }
            val uvs = if (source.hasUv0()) checkNotNull(source.getUv0()) else FloatArray(vertexCount * 2)
            indices = checkNotNull(source.getTriangleIndices())
            record = IntArray(vertexCount * TEMPLATE_WORDS)
            for (i in 0 until vertexCount) {
                val o = i * TEMPLATE_WORDS
                for (c in 0 until 3) record[o + c] = positions[i * 3 + c].toRawBits()
                for (c in 0 until 3) record[o + 3 + c] = normals[i * 3 + c].toRawBits()
                for (c in 0 until 4) record[o + 6 + c] = tangents[i * 4 + c].toRawBits()
                record[o + 10] = uvs[i * 2].toRawBits()
                record[o + 11] = uvs[i * 2 + 1].toRawBits()
                record[o + 12] = WHITE
            }
        }
    }

    companion object {
        /**
         * Position, normal, tangent, uv and color. A raw mesh gets none of these filled in for it: without
         * the normal or a white color, lit surfaces come out as dark glass.
         */
        private const val TEMPLATE_WORDS = 13

        /** Opaque white as four unsigned bytes. */
        internal const val WHITE = -1

        /** The template words, the joint indices (two words) and the weights (four). */
        private const val WORDS = TEMPLATE_WORDS + 2 + 4
        private val ONE = 1f.toRawBits()

        private val ROOT = Transform(Vector3(0f, 0f, 0f), Quat(0f, 0f, 0f, 1f), Vector3(1f, 1f, 1f))
        private val HIDDEN = Transform(Vector3(0f, -50f, 0f), Quat(0f, 0f, 0f, 1f), Vector3(0f, 0f, 0f))

        /* Everything the table draws, from the floor to bottles thrown high, the shelf and the recycler. */
        private val BOUNDS = BoundingBox(Vector3(0f, 0.6f, -0.3f), Vector3(3f, 2.5f, 3f))

        /*
         * Each pose sends every joint, so changes nobody can see at arm's length do not make one:
         * under 0.4 mm, about a quarter degree, or 0.2 % in scale.
         */
        private const val MOVE = 4e-4f
        private const val TURN = 2e-3f
        private const val GROW = 2e-3f

        private fun near(a: Float, b: Float, tolerance: Float) = abs(a - b) < tolerance

        private fun ints(data: IntArray) =
            object : RawMeshBufferWriter {
                override fun write(buffer: ByteBuffer): Boolean {
                    buffer.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().put(data)
                    return true
                }
            }

    }
}

/** The log tag the game writes under, so render diagnostics read alongside the frame stats. */
internal const val LOG_TAG = "Flipworks"

/** Renderer calls made since the last [take]: what a frame costs, since each one hops threads. */
object RendererCalls {
    var count = 0

    fun take(): Int = count.also { count = 0 }
}
