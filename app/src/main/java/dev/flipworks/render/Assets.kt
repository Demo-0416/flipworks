package dev.flipworks.render

import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Vector2
import dev.flipworks.sim.BottleSize
import dev.flipworks.sim.Tier
import dev.flipworks.sim.Workshop

/** Meshes and materials shared by the scene views, built once per launch. */
class Assets(val gpu: Gpu) {
    val bottleMesh: List<MeshResource>
    val bottleMaterial: List<Material>
    val goldenMaterial: List<Material>

    val shadow = gpu.unlit(gpu.texture(Textures.shadow(), "shadow"), BlendingMode.TRANSPARENT, depthWrite = false)

    private val glowRing = gpu.texture(Textures.glowRing(), "glow_ring")
    val ringIdle = gpu.unlit(gpu.texture(Textures.ring(0xFF4FE3FF.toInt()), "ring_idle"), BlendingMode.TRANSPARENT, depthWrite = false)
    val ringPressed = gpu.unlit(gpu.texture(Textures.ring(0xFFFFB02E.toInt()), "ring_pressed"), BlendingMode.TRANSPARENT, depthWrite = false)
    val ringPalm = gpu.unlit(gpu.texture(Textures.ring(0xFF7CFF9A.toInt()), "ring_palm"), BlendingMode.TRANSPARENT, depthWrite = false)
    val shockwave = gpu.unlit(glowRing, BlendingMode.ADD, tint = Gpu.color(0xFFFF9A3C), depthWrite = false)
    val whirl = gpu.unlit(glowRing, BlendingMode.ADD, tint = Gpu.color(0xFF9AE6FF, 0.7f), depthWrite = false)

    private val sparkleTexture = gpu.texture(Textures.sparkle(), "sparkle")
    val sparkleGold = gpu.unlit(sparkleTexture, BlendingMode.ADD, tint = Gpu.color(0xFFFFD84F), depthWrite = false)
    val sparkleWhite = gpu.unlit(sparkleTexture, BlendingMode.ADD, tint = Gpu.color(0xFFE8F6FF), depthWrite = false)
    val sparklePink = gpu.unlit(sparkleTexture, BlendingMode.ADD, tint = Gpu.color(0xFFFF6FC8), depthWrite = false)

    private val puffTexture = gpu.texture(Textures.puff(), "puff")
    val flame = gpu.unlit(puffTexture, BlendingMode.ADD, tint = Gpu.color(0xFFFF8A2A), depthWrite = false)
    val dust = gpu.unlit(puffTexture, BlendingMode.TRANSPARENT, tint = Gpu.color(0xFFF2E6D0, 0.55f), depthWrite = false)

    /** Each glyph's rectangle in the atlas, as (u0, v0, u1, v1) with v0 at its bottom edge. */
    val glyphUv = FloatArray(Textures.glyphCount * 4)

    /** A glyph cell's width over its height. */
    val glyphAspect = Textures.GLYPH_W / Textures.GLYPH_H.toFloat()
    val glyphAdvance = FloatArray(Textures.glyphCount)
    val glyphMoney: Material
    val glyphCaps: Material
    val glyphBig: Material

    val cap = gpu.cylinder(0.011f, 0.007f)
    val capMaterial = gpu.lit(null, tint = Gpu.color(0xFFD8DDE2), roughness = 0.35f, metallic = 0.4f)

    /** A whole bot in one mesh, facing +Z: shell, visor, eyes and a rotor guard on top. */
    val bot: MeshResource =
        PartsMesh(BOT_PALETTE.size).run {
            ellipsoid(0f, 0f, 0f, 0.03f, 0.03f, 0.03f, cell = 0)
            ellipsoid(0f, 0.004f, 0.019f, 0.021f, 0.011f, 0.013f, cell = 1)
            for (side in listOf(-1f, 1f)) ellipsoid(side * 0.0085f, 0.005f, 0.0305f, 0.0055f, 0.0065f, 0.004f, cell = 2, rings = 6, segments = 10)
            ellipsoid(0f, 0.031f, 0f, 0.003f, 0.006f, 0.003f, cell = 3, rings = 4, segments = 8)
            ellipsoid(0f, 0.036f, 0f, 0.03f, 0.0015f, 0.0035f, cell = 3, rings = 4, segments = 8)
            ellipsoid(0f, 0.036f, 0f, 0.0035f, 0.0015f, 0.03f, cell = 3, rings = 4, segments = 8)
            torus(0f, 0.036f, 0f, 0.032f, 0.0025f, cell = 3)
            build(gpu, "bot")
        }
    val botMaterial = gpu.lit(gpu.texture(Textures.palette(BOT_PALETTE), "bot_palette", mipmaps = false), roughness = 0.3f)

    /** The bowling ball, centered: a glossy shell with a pale band and three finger holes so its roll shows. */
    val ball: MeshResource =
        PartsMesh(BALL_PALETTE.size).run {
            val r = Workshop.BALL_RADIUS
            ellipsoid(0f, 0f, 0f, r, r, r, cell = 0, rings = 16, segments = 24)
            torus(0f, 0f, 0f, r * 0.985f, r * 0.06f, cell = 1, segments = 32)
            ellipsoid(0f, r * 0.97f, -r * 0.18f, r * 0.13f, r * 0.05f, r * 0.13f, cell = 2, rings = 4, segments = 10)
            ellipsoid(-r * 0.2f, r * 0.95f, r * 0.17f, r * 0.11f, r * 0.05f, r * 0.11f, cell = 2, rings = 4, segments = 10)
            ellipsoid(r * 0.2f, r * 0.95f, r * 0.17f, r * 0.11f, r * 0.05f, r * 0.11f, cell = 2, rings = 4, segments = 10)
            build(gpu, "ball")
        }
    val ballMaterial = gpu.lit(gpu.texture(Textures.palette(BALL_PALETTE), "ball_palette", mipmaps = false), roughness = 0.12f)

    val cork = gpu.cylinder(0.009f, 0.02f)
    val corkMaterial = gpu.lit(null, tint = Gpu.color(0xFFC8955A), roughness = 0.85f)

    init {
        val meshes = ArrayList<MeshResource>()
        val normal = ArrayList<Material>()
        val golden = ArrayList<Material>()
        for (tier in Tier.entries) {
            val style = BottleStyle.of(tier)
            val h = BottleSize.HEIGHT
            val r = BottleSize.RADIUS
            val profile = style.profile.map { (pr, py) -> Vector2(pr * r, py * h - h / 2f) }
            meshes += gpu.lathe(profile, style.segments, "bottle_${tier.name.lowercase()}", -h / 2f, h / 2f)
            val emblem = tier.zh.take(1)
            normal +=
                gpu.lit(
                    gpu.texture(Textures.bottleSkin(style, emblem, golden = false), "skin_${tier.name.lowercase()}"),
                    roughness = style.roughness,
                    metallic = style.metallic,
                    glow = Gpu.color(style.glow),
                )
            golden +=
                gpu.lit(
                    gpu.texture(Textures.bottleSkin(style, emblem, golden = true), "gold_${tier.name.lowercase()}"),
                    roughness = 0.25f,
                    metallic = 0.2f,
                    glow = Gpu.color(0xFF4A3208),
                )
        }
        bottleMesh = meshes
        bottleMaterial = normal
        goldenMaterial = golden

        val atlas = gpu.texture(Textures.glyphAtlas(glyphAdvance), "glyphs")
        val rows = (Textures.glyphCount + Textures.GLYPH_COLUMNS - 1) / Textures.GLYPH_COLUMNS
        val texW = (Textures.GLYPH_W * Textures.GLYPH_COLUMNS).toFloat()
        val texH = (Textures.GLYPH_H * rows).toFloat()
        for (i in 0 until Textures.glyphCount) {
            val col = i % Textures.GLYPH_COLUMNS
            val row = i / Textures.GLYPH_COLUMNS
            glyphUv[i * 4] = col * Textures.GLYPH_W / texW
            glyphUv[i * 4 + 1] = 1f - (row + 1) * Textures.GLYPH_H / texH
            glyphUv[i * 4 + 2] = (col + 1) * Textures.GLYPH_W / texW
            glyphUv[i * 4 + 3] = 1f - row * Textures.GLYPH_H / texH
        }
        glyphMoney = gpu.unlit(atlas, BlendingMode.TRANSPARENT, tint = Gpu.color(0xFFFFE066), depthWrite = false)
        glyphCaps = gpu.unlit(atlas, BlendingMode.TRANSPARENT, tint = Gpu.color(0xFF7FE8FF), depthWrite = false)
        glyphBig = gpu.unlit(atlas, BlendingMode.TRANSPARENT, tint = Gpu.color(0xFFFF7AD0), depthWrite = false)
    }

    private companion object {
        /** Shell, visor, eyes, rotor guard. */
        val BOT_PALETTE = intArrayOf(0xFFF4F1EA.toInt(), 0xFF102028.toInt(), 0xFF4FE3FF.toInt(), 0xFFD5DEE6.toInt())

        /** Shell, band, holes. */
        val BALL_PALETTE = intArrayOf(0xFF3B1E7A.toInt(), 0xFFFFC94A.toInt(), 0xFF120A22.toInt())
    }
}
