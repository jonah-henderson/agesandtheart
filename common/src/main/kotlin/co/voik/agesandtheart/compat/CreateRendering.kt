package co.voik.agesandtheart.compat

import co.voik.agesandtheart.Constants
import co.voik.agesandtheart.platform.Services
import net.minecraft.client.Camera
import net.minecraft.client.renderer.LevelRenderer
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.client.renderer.state.level.LevelRenderState
import org.joml.Matrix4fc
import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * Tells Flywheel, which draws Create's machines and the game's chests, bells, shulker boxes and minecarts, of a level
 * renderer that is not the player's.
 *
 * Flywheel hangs a context on every [LevelRenderer] as it is built, holding the player's render state, and is given a
 * projection only by the player's own frame. Left so, it draws into an astrite mirror as the player's camera sees, through
 * no projection at all.
 *
 * Reached by name, as [CreateLevels] is and for the same reason. Client only.
 */
object CreateRendering {

    private const val CREATE = "create"
    private const val FLYWHEEL = "com.zurrtum.create.client.flywheel"

    private class Bridge(
        /** Flywheel's context, on a [LevelRenderer]. */
        val context: Field,
        val contextsRenderState: Field,
        val updateProjection: Method,
        /** Has a [CameraRenderState] note which way its camera looks. */
        val updateCamera: Method,
    )

    /** Null where Create Fly is not installed, or is not shaped as expected. */
    private val bridge: Bridge? by lazy(::findBridge)

    /** [renderer] draws what [renderState] holds, rather than what the player's does. */
    fun drawsFrom(renderer: LevelRenderer, renderState: LevelRenderState) {
        val bridge = bridge ?: return
        bridge.contextsRenderState.set(bridge.context.get(renderer), renderState)
    }

    /** [renderer] is about to draw what was extracted for it from [camera], which [state] describes. */
    fun seenFrom(renderer: LevelRenderer, camera: Camera, state: CameraRenderState) {
        val bridge = bridge ?: return
        bridge.updateCamera.invoke(state, camera)
        bridge.updateProjection.invoke(renderer, state.projectionMatrix)
    }

    private fun findBridge(): Bridge? {
        if (!Services.PLATFORM.isModLoaded(CREATE)) return null
        return try {
            val contextType = Class.forName("$FLYWHEEL.impl.event.RenderContextImpl")
            val contextHolder = Class.forName("$FLYWHEEL.impl.event.RenderContextHolder")
            val cameraHolder = Class.forName("$FLYWHEEL.backend.engine.uniform.CameraInfoHolder")
            val context = LevelRenderer::class.java.declaredFields.firstOrNull { it.type == contextType }
                ?: throw NoSuchFieldException("no ${contextType.simpleName} on LevelRenderer")
            context.isAccessible = true
            Bridge(
                context = context,
                contextsRenderState = contextType.getField("levelRenderState"),
                updateProjection = contextHolder.getMethod("flywheel\$updateProjection", Matrix4fc::class.java),
                updateCamera = cameraHolder.getMethod("flywheel\$update", Camera::class.java),
            )
        } catch (moved: ReflectiveOperationException) {
            Constants.LOG.warn("Create is not the shape expected, so its machines may be drawn wrong in a mirror", moved)
            null
        }
    }
}
