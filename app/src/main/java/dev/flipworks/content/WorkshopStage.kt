package dev.flipworks.content

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.util.Log
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ViewCoordinateSpace
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.AttachmentPanelStyle
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.dsl.registerSystem
import com.pico.spatial.ui.foundation.dsl.unregisterSystem
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialPointerEvent
import com.pico.spatial.ui.platform.Material
import com.pico.spatial.ui.platform.MaterialHighlight
import dev.flipworks.game.ActiveSession
import dev.flipworks.game.DebugBridge
import dev.flipworks.game.GameFrameSystem
import dev.flipworks.game.GameSession
import dev.flipworks.game.NoActions
import dev.flipworks.game.UiModel
import dev.flipworks.render.RoomView
import dev.flipworks.sim.Vec3
import dev.flipworks.ui.HudPanel
import dev.flipworks.ui.MenuPanel
import dev.flipworks.ui.PowersPanel
import dev.flipworks.ui.ShopPanel

private const val HUD = "hud"
private const val SHOP = "shop"
private const val POWERS = "powers"
private const val MENU = "menu"

/** Holds what the pointer handler needs once the SpatialView has built its scene. */
private class SceneRef {
    @Volatile var content: SpatialViewContent? = null
    @Volatile var session: GameSession? = null
    var logged = 0
}

/** The whole game: one Full Space stage with the workshop, the table and three panels. */
@Composable
fun WorkshopStage() {
    val context = LocalContext.current
    val ui = remember { mutableStateOf(UiModel()) }
    val model by ui
    val scene = remember { SceneRef() }
    // The panels draw their own wooden frames, so the platform's glass backing is left off.
    val panelStyle = remember { AttachmentPanelStyle(backgroundMaterial = Material.None, cornerRadius = 30.dp, highlight = MaterialHighlight.Hidden) }

    RequestHandTracking(context)
    DisposableEffect(Unit) {
        registerSystem<GameFrameSystem>()
        val receiver = DebugBridge.register(context)
        onDispose {
            unregisterSystem<GameFrameSystem>()
            receiver?.let { runCatching { context.unregisterReceiver(it) } }
            ActiveSession.current = null
            scene.session?.close()
            scene.session = null
        }
    }

    SpatialView(
        modifier =
            Modifier.fillMaxSize().pointerInput(Unit) {
                detectSpatialPointerEvent(context, TargetEntity.any()) { events ->
                    val info = events.firstOrNull() ?: return@detectSpatialPointerEvent false
                    val content = scene.content ?: return@detectSpatialPointerEvent false
                    val session = scene.session ?: return@detectSpatialPointerEvent false
                    val onTable = info.targetedEntity?.getName() == RoomView.TABLETOP
                    // The hit arrives in view space; the root and the scene share one space.
                    val local =
                        if (onTable) {
                            val inRoot = content.convertPosition(Vector3(info.x, info.y, info.z), ViewCoordinateSpace.Local, session.root)
                            session.toTable(Vec3(inRoot.x, inRoot.y, inRoot.z))
                        } else {
                            null
                        }
                    if (scene.logged < 400 && (info.isDownEvent() || info.isUpEvent() || scene.logged % 10 == 0)) {
                        Log.i(GameSession.TAG, "pointer down=${info.isDownEvent()} up=${info.isUpEvent()} pressed=${info.pressed} target=${info.targetedEntity?.getName()} table=$local kind=${info.kind}")
                    }
                    scene.logged++
                    session.pointer(local, info.isDownEvent(), info.isUpEvent())
                    onTable || info.pressed
                }
            },
        attachments = {
            AttachmentPanel(id = HUD, style = panelStyle) { HudPanel(model.hud, scene.session ?: NoActions) }
            AttachmentPanel(id = SHOP, style = panelStyle) { ShopPanel(model.purse, model.shop, model.company, scene.session ?: NoActions) }
            AttachmentPanel(id = POWERS, style = panelStyle) { PowersPanel(model.powers, scene.session ?: NoActions) }
            AttachmentPanel(id = MENU, style = panelStyle) { MenuPanel(model.ready, model.menu, scene.session ?: NoActions) }
        },
        initial = { content, attachments ->
            val root = Entity().apply { setName("world") }
            content.addEntity(root)
            val session = GameSession(context, root, ui)
            // Attachment entities only render once they are part of the scene.
            session.hud = attachments.entity(HUD)?.also { content.addEntity(it) }
            session.shopPanel = attachments.entity(SHOP)?.also { content.addEntity(it) }
            session.powersPanel = attachments.entity(POWERS)?.also { content.addEntity(it) }
            session.menuPanel = attachments.entity(MENU)?.also { content.addEntity(it) }
            scene.content = content
            scene.session = session
            ActiveSession.current = session
        },
    )
}

@Composable
private fun RequestHandTracking(context: Context) {
    LaunchedEffect(Unit) {
        val activity = context.findActivity() ?: return@LaunchedEffect
        if (ContextCompat.checkSelfPermission(context, GameSession.HAND_TRACKING_PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(activity, arrayOf(GameSession.HAND_TRACKING_PERMISSION), 7)
        }
    }
}

private tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
