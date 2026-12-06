package dev.flipworks.render

import android.graphics.Bitmap
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MaterialTextureParameter
import com.pico.spatial.core.ecs.resource.MaterialTextureSampler
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.Resource
import com.pico.spatial.core.ecs.resource.SamplerMagFilter
import com.pico.spatial.core.ecs.resource.SamplerMinFilter
import com.pico.spatial.core.ecs.resource.SamplerWrapMode
import com.pico.spatial.core.ecs.resource.TextureCreateOption
import com.pico.spatial.core.ecs.resource.TextureMipmapMode
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.Vector4
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Owns every GPU resource the game creates and closes them together. Resources are promoted to
 * global scope because they outlive the composition that created them.
 */
class Gpu : AutoCloseable {
    private val owned = mutableListOf<Resource>()
    private val lit = mutableListOf<LitMaterial>()

    private class LitMaterial(val material: PhysicallyBasedMaterial, val tint: Color4, val glow: Color4)

    /**
     * Fill light added to every lit material as emissive color, as a stand-in for environment
     * lighting when the stage has none. Zero once image-based lighting is in place.
     */
    var ambient = 0f
        set(value) {
            field = value
            for (m in lit) m.material.setEmissiveColor(emissive(m.tint, m.glow))
        }

    fun <T : Resource> own(resource: T): T {
        resource.toGlobal()
        owned += resource
        return resource
    }

    /** Closes [resource] ahead of the rest, for one that was replaced. */
    fun release(resource: Resource) {
        if (owned.remove(resource)) runCatching { resource.close() }
    }

    fun texture(bitmap: Bitmap, name: String, mipmaps: Boolean = true): TextureResource =
        own(
            TextureResource.create(
                bitmap,
                TextureCreateOption().apply {
                    this.name = name
                    mipmapMode = if (mipmaps) TextureMipmapMode.GENERATE_ALL else TextureMipmapMode.NONE
                },
            )
        )

    /** Flat color that ignores lights: decals, glows, text and anything that should read as light. */
    fun unlit(texture: TextureResource?, blending: BlendingMode = BlendingMode.OPAQUE, tint: Color4 = WHITE, repeat: Boolean = false, depthWrite: Boolean = true): UnlitMaterial =
        own(UnlitMaterial.create(blending)).apply {
            setCullingMode(MaterialCullingMode.NONE)
            setBaseColor(tint)
            setApplyToneMapping(false)
            if (!depthWrite) setDepthWrite(false)
            if (blending == BlendingMode.MASKED) setOpacityThreshold(0.5f)
            if (texture != null) setBaseColorTextureParameter(MaterialTextureParameter(texture, sampler(repeat), 0))
        }

    /**
     * Physically based surface. [glow] is light the surface gives off on its own (signs, lamps);
     * the [ambient] fill is added on top of it.
     */
    fun lit(
        texture: TextureResource?,
        tint: Color4 = WHITE,
        roughness: Float = 0.6f,
        metallic: Float = 0f,
        glow: Color4 = BLACK,
        repeat: Boolean = false,
        blending: BlendingMode = BlendingMode.OPAQUE,
        doubleSided: Boolean = true,
    ): PhysicallyBasedMaterial =
        own(PhysicallyBasedMaterial.create(blending)).apply {
            setCullingMode(if (doubleSided) MaterialCullingMode.NONE else MaterialCullingMode.BACK)
            setBaseColor(tint)
            setRoughness(roughness)
            setMetallic(metallic)
            if (texture != null) {
                val parameter = MaterialTextureParameter(texture, sampler(repeat), 0)
                setBaseColorTextureParameter(parameter)
                setEmissiveTextureParameter(parameter)
            }
            setEmissiveColor(emissive(tint, glow))
            lit += LitMaterial(this, tint, glow)
        }

    private fun emissive(tint: Color4, glow: Color4) =
        Color4(glow.red + tint.red * ambient, glow.green + tint.green * ambient, glow.blue + tint.blue * ambient, 1f)

    private fun sampler(repeat: Boolean) =
        MaterialTextureSampler().apply {
            magFilter = SamplerMagFilter.LINEAR
            minFilter = SamplerMinFilter.LINEAR_MIPMAP_LINEAR
            val wrap = if (repeat) SamplerWrapMode.REPEAT else SamplerWrapMode.CLAMP_TO_EDGE
            sWrapMode = wrap
            tWrapMode = wrap
        }

    fun mesh(model: MeshModel, min: Vector3, max: Vector3, name: String): MeshResource =
        own(MeshResource.createWithMeshModel(model, box(min, max), name))

    fun box(w: Float, h: Float, d: Float, corner: Float = 0f): MeshResource = own(MeshResource.createBox(Vector3(w, h, d), corner))

    fun sphere(radius: Float): MeshResource = own(MeshResource.createSphere(radius))

    fun cylinder(radius: Float, height: Float): MeshResource = own(MeshResource.createCylinder(radius = radius, height = height))

    fun cone(radius: Float, height: Float): MeshResource = own(MeshResource.createCone(radius = radius, height = height))

    /*
     * The renderer samples v = 0 at the bottom row of a texture, so every mesh here puts v = 0 at
     * the bottom edge of what should appear upright.
     */

    /** 1×1 quad facing +Z centered on its pivot, for billboards and labels. */
    fun quad(name: String = "quad"): MeshResource {
        val positions = listOf(v(-0.5f, -0.5f, 0f), v(0.5f, -0.5f, 0f), v(0.5f, 0.5f, 0f), v(-0.5f, 0.5f, 0f))
        val normals = List(4) { v(0f, 0f, 1f) }
        val uvs = listOf(Vector2(0f, 0f), Vector2(1f, 0f), Vector2(1f, 1f), Vector2(0f, 1f))
        val model = MeshModel(positions, listOf(0, 1, 2, 0, 2, 3), normals, tangents(4), uvs)
        return mesh(model, v(-0.5f, -0.5f, -0.01f), v(0.5f, 0.5f, 0.01f), name)
    }

    /** [w] × [h] quad facing +Z centered on its pivot, showing the texture between (u0, v0) and (u1, v1). */
    fun quad(name: String, w: Float, h: Float, u0: Float, v0: Float, u1: Float, v1: Float): MeshResource {
        val x = w / 2f
        val y = h / 2f
        val positions = listOf(v(-x, -y, 0f), v(x, -y, 0f), v(x, y, 0f), v(-x, y, 0f))
        val normals = List(4) { v(0f, 0f, 1f) }
        val uvs = listOf(Vector2(u0, v0), Vector2(u1, v0), Vector2(u1, v1), Vector2(u0, v1))
        val model = MeshModel(positions, listOf(0, 1, 2, 0, 2, 3), normals, tangents(4), uvs)
        return mesh(model, v(-x, -y, -0.01f), v(x, y, 0.01f), name)
    }

    /**
     * Quad lying on the XZ plane facing +Y; [uRepeat] × [vRepeat] tiles its texture. The top of the
     * texture points to −Z, away from the player.
     */
    fun flat(name: String, uRepeat: Float = 1f, vRepeat: Float = 1f): MeshResource {
        val positions = listOf(v(-0.5f, 0f, 0.5f), v(0.5f, 0f, 0.5f), v(0.5f, 0f, -0.5f), v(-0.5f, 0f, -0.5f))
        val normals = List(4) { v(0f, 1f, 0f) }
        val uvs = listOf(Vector2(0f, 0f), Vector2(uRepeat, 0f), Vector2(uRepeat, vRepeat), Vector2(0f, vRepeat))
        val model = MeshModel(positions, listOf(0, 1, 2, 0, 2, 3), normals, tangents(4), uvs)
        return mesh(model, v(-0.5f, -0.01f, -0.5f), v(0.5f, 0.01f, 0.5f), name)
    }

    /**
     * Wall quad facing +Z, [w] wide and [h] tall with its pivot at the bottom center; the texture
     * repeats every [tile] meters.
     */
    fun wall(w: Float, h: Float, tileU: Float, tileV: Float, name: String): MeshResource {
        val positions = listOf(v(-w / 2f, 0f, 0f), v(w / 2f, 0f, 0f), v(w / 2f, h, 0f), v(-w / 2f, h, 0f))
        val normals = List(4) { v(0f, 0f, 1f) }
        val uvs = listOf(Vector2(0f, 0f), Vector2(w / tileU, 0f), Vector2(w / tileU, h / tileV), Vector2(0f, h / tileV))
        val model = MeshModel(positions, listOf(0, 1, 2, 0, 2, 3), normals, tangents(4), uvs)
        return mesh(model, v(-w / 2f, 0f, -0.01f), v(w / 2f, h, 0.01f), name)
    }

    /**
     * Surface of revolution around +Y. [profile] runs from the bottom center to the top center as
     * (radius, y) pairs; listing a point twice makes a hard edge there. u wraps around the axis and
     * v follows height between [bottom] and [top], so textures map to heights directly.
     */
    fun lathe(profile: List<Vector2>, segments: Int, name: String, bottom: Float, top: Float): MeshResource {
        val n = profile.size
        // Outward normal of the profile segment from a to b, in (radius, y).
        fun segmentNormal(a: Vector2, b: Vector2): Vector2? {
            val dr = b.x - a.x
            val dy = b.y - a.y
            val len = sqrt(dr * dr + dy * dy)
            return if (len < 1e-6f) null else Vector2(dy / len, -dr / len)
        }
        val profileNormals = Array(n) { i ->
            // A duplicated point ends one smooth run and starts the next, so each copy takes one side.
            val before = if (i > 0) segmentNormal(profile[i - 1], profile[i]) else null
            val after = if (i < n - 1) segmentNormal(profile[i], profile[i + 1]) else null
            val endsRun = i < n - 1 && isSame(profile[i], profile[i + 1])
            val startsRun = i > 0 && isSame(profile[i - 1], profile[i])
            var sx = 0f
            var sy = 0f
            if (before != null && !startsRun) {
                sx += before.x
                sy += before.y
            }
            if (after != null && !endsRun) {
                sx += after.x
                sy += after.y
            }
            val len = sqrt(sx * sx + sy * sy)
            if (len < 1e-6f) Vector2(0f, if (i == 0) -1f else 1f) else Vector2(sx / len, sy / len)
        }
        val positions = ArrayList<Vector3>(n * (segments + 1))
        val normals = ArrayList<Vector3>(n * (segments + 1))
        val uvs = ArrayList<Vector2>(n * (segments + 1))
        val tangents = ArrayList<Vector4>(n * (segments + 1))
        var maxR = 0f
        for (i in 0 until n) {
            val p = profile[i]
            val pn = profileNormals[i]
            maxR = maxOf(maxR, p.x)
            for (s in 0..segments) {
                val a = s * 2f * PI.toFloat() / segments
                val c = cos(a)
                val sn = sin(a)
                positions += v(c * p.x, p.y, sn * p.x)
                normals += v(c * pn.x, pn.y, sn * pn.x)
                // The angle runs from +X toward +Z, which is right to left for someone looking at the
                // outside, so u runs against it or every label reads mirrored.
                tangents += Vector4(sn, 0f, -c, 1f)
                uvs += Vector2(1f - s / segments.toFloat(), ((p.y - bottom) / (top - bottom)).coerceIn(0f, 1f))
            }
        }
        val indices = ArrayList<Int>()
        val stride = segments + 1
        for (i in 0 until n - 1) {
            if (isSame(profile[i], profile[i + 1])) continue
            for (s in 0 until segments) {
                val a = i * stride + s
                val b = a + stride
                indices += listOf(a, b, a + 1, a + 1, b, b + 1)
            }
        }
        val model = MeshModel(positions, indices, normals, tangents, uvs)
        return mesh(model, v(-maxR, bottom, -maxR), v(maxR, top, maxR), name)
    }

    private fun isSame(a: Vector2, b: Vector2) = kotlin.math.abs(a.x - b.x) < 1e-6f && kotlin.math.abs(a.y - b.y) < 1e-6f

    override fun close() {
        owned.asReversed().forEach { runCatching { it.close() } }
        owned.clear()
        lit.clear()
    }

    private fun v(x: Float, y: Float, z: Float) = Vector3(x, y, z)

    /** Culling bounds from corners; the SDK constructor takes a center and half extent instead. */
    private fun box(min: Vector3, max: Vector3) =
        BoundingBox(
            v((min.x + max.x) / 2f, (min.y + max.y) / 2f, (min.z + max.z) / 2f),
            v((max.x - min.x) / 2f, (max.y - min.y) / 2f, (max.z - min.z) / 2f),
        )

    private fun tangents(n: Int) = List(n) { Vector4(1f, 0f, 0f, 1f) }

    companion object {
        val WHITE = Color4(1f, 1f, 1f, 1f)
        val BLACK = Color4(0f, 0f, 0f, 1f)

        fun color(argb: Long, alpha: Float = 1f): Color4 {
            val c = argb.toInt()
            return Color4(((c shr 16) and 0xFF) / 255f, ((c shr 8) and 0xFF) / 255f, (c and 0xFF) / 255f, alpha)
        }
    }
}
