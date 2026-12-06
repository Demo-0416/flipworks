package dev.flipworks.render

import dev.flipworks.sim.Tier

/**
 * How one tier of bottle looks. The silhouette is a lathe profile of (radius, height) pairs in
 * fractions of the bottle's full radius and height, from the bottom center to the top center; a
 * pair written twice makes a hard edge. Heights in [label] and [capFrom] are fractions too, and the
 * skin texture is painted to match them.
 */
class BottleStyle(
    val profile: List<Pair<Float, Float>>,
    val body: Long,
    val cap: Long,
    val capFrom: Float,
    val label: ClosedFloatingPointRange<Float>?,
    val labelColor: Long,
    val accent: Long,
    val roughness: Float,
    val metallic: Float = 0f,
    val glow: Long = 0xFF000000,
    val segments: Int = 20,
    val pattern: Pattern = Pattern.PLAIN,
) {
    enum class Pattern { PLAIN, RIDGES, WAVE, DOTS, STRIPE, FOIL, NEBULA, CIRCUIT }

    companion object {
        private fun edge(r: Float, y: Float) = listOf(r to y, r to y)

        private fun p(r: Float, y: Float) = listOf(r to y)

        fun of(tier: Tier): BottleStyle = STYLES[tier.ordinal]

        private val STYLES =
            listOf(
                // Water: ridged clear-blue plastic with a white sport cap.
                BottleStyle(
                    p(0f, 0f) + edge(0.84f, 0f) + p(0.92f, 0.04f) + p(0.92f, 0.17f) + p(0.84f, 0.2f) + p(0.92f, 0.23f) + p(0.92f, 0.55f) + p(0.84f, 0.58f) +
                        p(0.92f, 0.61f) + p(0.9f, 0.68f) + p(0.72f, 0.8f) + p(0.42f, 0.87f) + edge(0.38f, 0.88f) + edge(0.42f, 0.89f) + edge(0.42f, 1f) + p(0f, 1f),
                    body = 0xFFB9E3F2,
                    cap = 0xFFF5F7FA,
                    capFrom = 0.885f,
                    label = 0.26f..0.5f,
                    labelColor = 0xFF1E6FD0,
                    accent = 0xFFFFFFFF,
                    roughness = 0.25f,
                    pattern = Pattern.WAVE,
                ),
                // Lime soda: slender green glass with a long neck and a crown cap.
                BottleStyle(
                    p(0f, 0f) + edge(0.8f, 0f) + p(0.86f, 0.03f) + p(0.86f, 0.5f) + p(0.8f, 0.6f) + p(0.52f, 0.7f) + p(0.36f, 0.78f) + edge(0.32f, 0.89f) +
                        edge(0.36f, 0.9f) + edge(0.36f, 1f) + p(0f, 1f),
                    body = 0xFF3FA66B,
                    cap = 0xFFC8CDD2,
                    capFrom = 0.895f,
                    label = 0.18f..0.42f,
                    labelColor = 0xFFE9F76A,
                    accent = 0xFF237A47,
                    roughness = 0.12f,
                    pattern = Pattern.STRIPE,
                ),
                // Orange juice: wide carton-like bottle with a big green cap.
                BottleStyle(
                    p(0f, 0f) + edge(0.94f, 0f) + p(1f, 0.04f) + p(1f, 0.64f) + p(0.94f, 0.72f) + p(0.74f, 0.79f) + edge(0.62f, 0.81f) + edge(0.68f, 0.82f) +
                        edge(0.68f, 1f) + p(0f, 1f),
                    body = 0xFFFF9B2F,
                    cap = 0xFF3DB24A,
                    capFrom = 0.815f,
                    label = 0.16f..0.56f,
                    labelColor = 0xFFFFF4DE,
                    accent = 0xFFFF7A00,
                    roughness = 0.3f,
                    pattern = Pattern.DOTS,
                ),
                // Grape sparkling water: round purple belly on a short neck.
                BottleStyle(
                    p(0f, 0f) + edge(0.6f, 0f) + p(0.86f, 0.07f) + p(1f, 0.24f) + p(1f, 0.42f) + p(0.86f, 0.58f) + p(0.56f, 0.68f) + p(0.37f, 0.74f) +
                        edge(0.33f, 0.86f) + edge(0.38f, 0.87f) + edge(0.38f, 1f) + p(0f, 1f),
                    body = 0xFF7A3CB0,
                    cap = 0xFFD7B8F2,
                    capFrom = 0.865f,
                    label = 0.2f..0.44f,
                    labelColor = 0xFFF3E9FF,
                    accent = 0xFF5A1E8C,
                    roughness = 0.1f,
                    pattern = Pattern.DOTS,
                ),
                // Cola: the waisted contour bottle, dark with a red band.
                BottleStyle(
                    p(0f, 0f) + edge(0.8f, 0f) + p(0.88f, 0.04f) + p(0.9f, 0.14f) + p(0.74f, 0.28f) + p(0.72f, 0.36f) + p(0.9f, 0.5f) + p(0.88f, 0.6f) +
                        p(0.62f, 0.72f) + p(0.37f, 0.82f) + edge(0.32f, 0.9f) + edge(0.37f, 0.91f) + edge(0.37f, 1f) + p(0f, 1f),
                    body = 0xFF3A1510,
                    cap = 0xFFE53935,
                    capFrom = 0.905f,
                    label = 0.4f..0.56f,
                    labelColor = 0xFFE53935,
                    accent = 0xFFFFFFFF,
                    roughness = 0.08f,
                    pattern = Pattern.WAVE,
                ),
                // Champagne: dark green shoulders and a gold foil neck.
                BottleStyle(
                    p(0f, 0f) + edge(0.92f, 0f) + p(0.97f, 0.04f) + p(0.97f, 0.52f) + p(0.9f, 0.62f) + p(0.62f, 0.73f) + p(0.38f, 0.8f) + p(0.34f, 0.88f) +
                        edge(0.4f, 0.93f) + edge(0.36f, 1f) + p(0f, 1f),
                    body = 0xFF1E3B27,
                    cap = 0xFFE9C45C,
                    capFrom = 0.74f,
                    label = 0.24f..0.44f,
                    labelColor = 0xFFF6EBCF,
                    accent = 0xFFC99A2E,
                    roughness = 0.1f,
                    pattern = Pattern.FOIL,
                ),
                // Nebula: a teardrop flask holding a small galaxy, stoppered with cork.
                BottleStyle(
                    p(0f, 0f) + edge(0.58f, 0f) + p(0.88f, 0.06f) + p(1f, 0.2f) + p(0.96f, 0.4f) + p(0.76f, 0.58f) + p(0.46f, 0.72f) + p(0.3f, 0.8f) +
                        edge(0.28f, 0.85f) + edge(0.32f, 0.86f) + edge(0.34f, 1f) + p(0f, 1f),
                    body = 0xFF1B1446,
                    cap = 0xFFB58A5A,
                    capFrom = 0.855f,
                    label = null,
                    labelColor = 0xFFFF7AD9,
                    accent = 0xFF63E6FF,
                    roughness = 0.08f,
                    glow = 0xFF2A1A5A,
                    pattern = Pattern.NEBULA,
                ),
                // Quantum: a six-sided crystal bottle traced with glowing circuits.
                BottleStyle(
                    p(0f, 0f) + edge(0.9f, 0f) + p(1f, 0.06f) + p(1f, 0.7f) + p(0.62f, 0.8f) + edge(0.36f, 0.84f) + edge(0.36f, 1f) + p(0f, 1f),
                    body = 0xFFE6F4FF,
                    cap = 0xFF20232B,
                    capFrom = 0.84f,
                    label = null,
                    labelColor = 0xFF2BE3FF,
                    accent = 0xFF2BE3FF,
                    roughness = 0.15f,
                    metallic = 0.3f,
                    glow = 0xFF0A3A48,
                    segments = 6,
                    pattern = Pattern.CIRCUIT,
                ),
            )
    }
}
