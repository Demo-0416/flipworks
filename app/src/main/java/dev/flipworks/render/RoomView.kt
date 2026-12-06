package dev.flipworks.render

import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import dev.flipworks.sim.Table
import kotlin.math.PI

/**
 * The workshop around the table: the table itself, walls, window, sign, shelf, lamps, the cap
 * recycler and the light. Everything is a child of the table entity, so table space is the local
 * space here and turning the table turns the room with it. Pieces that reach the floor are rebuilt
 * by [fit] whenever the table height changes.
 */
class RoomView(private val gpu: Gpu, private val table: Entity) {
    /** Hit by the pointer ray; its local hit point is where the ring touches the table. */
    val tabletop: Entity

    /** The room hangs from the table at floor level, [fit] lowers it by the table height. */
    private val room = Entity().apply { setName("room") }
    private val legs = ArrayList<Entity>()
    private val cords = ArrayList<Entity>()
    private val recyclerBody: Entity
    private val recyclerParts = ArrayList<Entity>()
    private val sun = Entity().apply { setName("sun") }
    private val light = DirectionalLightComponent(Color4(1f, 0.92f, 0.8f, 1f), 1800f, false)

    var height = 1f
        private set

    init {
        table.addChild(room)
        val surfaceWood = gpu.texture(Textures.tabletop(), "tabletop")
        val surface = gpu.lit(surfaceWood, roughness = 0.55f, repeat = true)
        val darkWood = gpu.lit(surfaceWood, tint = Gpu.color(0xFF7A5232), roughness = 0.6f)
        model(table, gpu.flat("table_surface", 2f, 1f), surface, 0f, 0.0015f, 0f, sx = 2f * Table.HALF_W, sz = 2f * Table.HALF_D)
        model(table, gpu.box(2f * Table.HALF_W + 0.08f, SLAB, 2f * Table.HALF_D + 0.08f, 0.012f), darkWood, 0f, -SLAB / 2f, 0f)
        val leg = gpu.box(1f, 1f, 1f)
        for (sx in floatArrayOf(-1f, 1f)) for (sz in floatArrayOf(-1f, 1f)) {
            legs += model(table, leg, darkWood, sx * (Table.HALF_W - 0.06f), 0f, sz * (Table.HALF_D - 0.06f))
        }

        tabletop = Entity().apply {
            setName(TABLETOP)
            components.set(
                CollisionComponent(
                    collisionShape = listOf(ShapeResource.createBox(Vector3(2f * Table.HALF_W + 0.12f, 0.02f, 2f * Table.HALF_D + 0.12f))),
                    physicsMaterial = PhysicsMaterialResource(),
                )
            )
            components.set(InteractableComponent())
        }
        table.addChild(tabletop)

        buildRoom()
        lamps()

        val recyclerTexture = gpu.texture(Textures.recycler(), "recycler")
        recyclerBody = model(room, gpu.box(1f, 1f, 1f, 0f), gpu.lit(recyclerTexture, roughness = 0.4f, metallic = 0.2f), RECYCLER_X, 0f, RECYCLER_Z)
        recyclerParts += model(table, gpu.box(0.26f, 0.06f, 0.22f, 0.01f), gpu.lit(null, tint = Gpu.color(0xFF263840), roughness = 0.5f), RECYCLER_X, RECYCLER_TOP + 0.03f, RECYCLER_Z)
        recyclerParts += model(table, gpu.cylinder(0.07f, 0.02f), gpu.unlit(null, tint = Gpu.color(0xFF101418)), RECYCLER_X, RECYCLER_TOP + 0.065f, RECYCLER_Z)
        showRecycler(false)

        sun.components.set(light)
        table.addChild(sun)
        aimSun(-55f, 20f)
        fit(height)
    }

    private fun buildRoom() {
        val floor = gpu.lit(gpu.texture(Textures.floor(), "floor"), roughness = 0.7f, repeat = true)
        model(room, gpu.flat("floor", 5f, 5f), floor, 0f, 0f, 0.6f, sx = ROOM_W, sz = ROOM_D)
        model(room, gpu.flat("rug"), gpu.lit(gpu.texture(Textures.rug(), "rug"), roughness = 0.95f), 0f, 0.004f, 0.25f, sx = 2.8f, sz = 2.0f)

        val paper = gpu.lit(gpu.texture(Textures.wallpaper(), "wallpaper"), roughness = 0.9f, repeat = true)
        val panel = gpu.lit(gpu.texture(Textures.paneling(), "paneling"), roughness = 0.8f, repeat = true)
        val wall = gpu.wall(ROOM_W, CEILING, 0.6f, 0.6f, "wall_long")
        val side = gpu.wall(ROOM_D, CEILING, 0.6f, 0.6f, "wall_short")
        val wainscot = gpu.wall(ROOM_W, WAINSCOT, 0.5f, 0.5f, "wainscot_long")
        val wainscotSide = gpu.wall(ROOM_D, WAINSCOT, 0.5f, 0.5f, "wainscot_short")
        val back = ROOM_Z - ROOM_D / 2f
        val front = ROOM_Z + ROOM_D / 2f
        model(room, wall, paper, 0f, 0f, back)
        model(room, wainscot, panel, 0f, 0f, back + 0.01f)
        model(room, wall, paper, 0f, 0f, front, Rotation.yaw(PI.toFloat()))
        model(room, wainscot, panel, 0f, 0f, front - 0.01f, Rotation.yaw(PI.toFloat()))
        model(room, side, paper, -ROOM_W / 2f, 0f, ROOM_Z, Rotation.yaw(PI.toFloat() / 2f))
        model(room, wainscotSide, panel, -ROOM_W / 2f + 0.01f, 0f, ROOM_Z, Rotation.yaw(PI.toFloat() / 2f))
        model(room, side, paper, ROOM_W / 2f, 0f, ROOM_Z, Rotation.yaw(-PI.toFloat() / 2f))
        model(room, wainscotSide, panel, ROOM_W / 2f - 0.01f, 0f, ROOM_Z, Rotation.yaw(-PI.toFloat() / 2f))
        val ceiling = gpu.unlit(null, tint = Gpu.color(0xFF3A3038))
        model(room, gpu.flat("ceiling"), ceiling, 0f, CEILING, ROOM_Z, Rotation(1f, 0f, 0f, 0f), sx = ROOM_W, sz = ROOM_D)
        val trim = gpu.lit(null, tint = Gpu.color(0xFF2A1A10), roughness = 0.6f)
        model(room, gpu.box(ROOM_W, 0.05f, 0.03f), trim, 0f, WAINSCOT, back + 0.02f)

        model(room, gpu.quad("window", 1.5f, 1.12f, 0f, 0f, 1f, 1f), gpu.unlit(gpu.texture(Textures.window(), "window")), -ROOM_W / 2f + 0.02f, 1.6f, -0.2f, Rotation.yaw(PI.toFloat() / 2f))
        model(room, gpu.quad("poster", 0.6f, 0.8f, 0f, 0f, 1f, 1f), gpu.lit(gpu.texture(Textures.poster(), "poster"), roughness = 0.8f), ROOM_W / 2f - 0.02f, 1.5f, -0.5f, Rotation.yaw(-PI.toFloat() / 2f))
        val sign = gpu.unlit(gpu.texture(Textures.neonSign(), "sign"), BlendingMode.ADD, depthWrite = false)
        model(room, gpu.quad("sign", 1.8f, 0.5625f, 0f, 0f, 1f, 1f), sign, 0f, 2.42f, back + 0.03f)

        // Two shelf boards for the collection, on brackets.
        for (y in floatArrayOf(SHELF_LOW, SHELF_HIGH)) {
            model(room, gpu.box(SHELF_W, 0.03f, SHELF_D, 0.005f), trim, 0f, y - 0.015f, back + SHELF_D / 2f + 0.01f)
        }
    }

    private fun lamps() {
        val shade = gpu.lit(null, tint = Gpu.color(0xFF1F4A44), roughness = 0.35f, metallic = 0.5f)
        val bulb = gpu.unlit(null, tint = Gpu.color(0xFFFFE6B0))
        val cord = gpu.unlit(null, tint = Gpu.color(0xFF111111))
        val shadeMesh = gpu.cone(0.13f, 0.12f)
        val bulbMesh = gpu.sphere(0.035f)
        val cordMesh = gpu.cylinder(0.004f, 1f)
        for (x in floatArrayOf(-LAMP_X, LAMP_X)) {
            model(table, shadeMesh, shade, x, LAMP_Y, LAMP_Z)
            model(table, bulbMesh, bulb, x, LAMP_Y - 0.05f, LAMP_Z)
            cords += model(table, cordMesh, cord, x, LAMP_Y, LAMP_Z)
        }
    }

    /** Stands the table [top] meters above the floor, stretching legs and cords to match. */
    fun fit(top: Float) {
        height = top
        place(room, 0f, -top, 0f)
        val legLength = top - SLAB
        for (leg in legs) {
            val p = leg.components[TransformComponent::class.java]?.position ?: continue
            place(leg, p.x, -SLAB - legLength / 2f, p.z, sx = 0.07f, sy = legLength, sz = 0.07f)
        }
        val cordLength = (CEILING - top - LAMP_Y).coerceAtLeast(0.05f)
        for (c in cords) {
            val p = c.components[TransformComponent::class.java]?.position ?: continue
            place(c, p.x, LAMP_Y + cordLength / 2f, p.z, sy = cordLength)
        }
        val bodyHeight = top + RECYCLER_TOP
        place(recyclerBody, RECYCLER_X, bodyHeight / 2f, RECYCLER_Z, sx = 0.3f, sy = bodyHeight, sz = 0.26f)
    }

    fun showRecycler(visible: Boolean) {
        // Called every frame; each enabled write is a call into the platform, so only on change.
        if (recyclerBody.selfEnabled == visible) return
        recyclerBody.enabled = visible
        for (p in recyclerParts) p.enabled = visible
    }

    /** Points the key light: [pitch] below the horizon and [yaw] around, in degrees. */
    fun aimSun(pitch: Float, yaw: Float) {
        sun.components[TransformComponent::class.java]?.setEulerAngles(EulerAngles(pitch, yaw, 0f))
    }

    fun setSun(intensity: Float) {
        light.intensity = intensity
    }

    private fun model(parent: Entity, mesh: MeshResource, material: Material, x: Float, y: Float, z: Float, rotation: Rotation = Rotation.NONE, sx: Float = 1f, sy: Float = 1f, sz: Float = 1f): Entity {
        val e = Entity()
        e.components.set(ModelComponent(mesh, material))
        parent.addChild(e)
        place(e, x, y, z, rotation, sx, sy, sz)
        return e
    }

    private fun place(e: Entity, x: Float, y: Float, z: Float, rotation: Rotation? = null, sx: Float = 1f, sy: Float = 1f, sz: Float = 1f) {
        e.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(x, y, z))
            if (rotation != null) setQuaternion(Quat(rotation.x, rotation.y, rotation.z, rotation.w))
            setScaleVector(Vector3(sx, sy, sz))
        }
    }

    companion object {
        const val TABLETOP = "tabletop"
        private const val SLAB = 0.05f
        private const val ROOM_W = 5.2f
        private const val ROOM_D = 5.0f

        /** Room center along Z: the back wall stands behind the table, the room opens behind the player. */
        private const val ROOM_Z = 0.7f
        private const val CEILING = 2.9f
        private const val WAINSCOT = 0.95f
        private const val SHELF_W = 1.9f
        private const val SHELF_D = 0.2f

        /** Shelf heights above the floor; the collection stands on them. */
        const val SHELF_LOW = 1.62f
        const val SHELF_HIGH = 1.95f

        /** Distance of the shelf's middle from the table center, along −Z. */
        const val SHELF_Z = -(ROOM_D / 2f - ROOM_Z) + SHELF_D / 2f + 0.01f
        private const val LAMP_X = 0.5f
        private const val LAMP_Y = 1.0f
        private const val LAMP_Z = -0.15f

        /**
         * The recycler stands on the floor off the right end of the table, outside the right
         * panel as seen from the player, so it never hides a row of abilities.
         */
        const val RECYCLER_X = Table.HALF_W + 0.35f
        const val RECYCLER_Z = -0.05f
        const val RECYCLER_TOP = 0.22f
    }
}
