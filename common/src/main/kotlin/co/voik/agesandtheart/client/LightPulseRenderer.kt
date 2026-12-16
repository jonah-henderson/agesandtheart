package co.voik.agesandtheart.client

import co.voik.agesandtheart.optics.LightPulse
import co.voik.ephemeris.Rgba
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.culling.Frustum
import net.minecraft.client.renderer.entity.EntityRenderer
import net.minecraft.client.renderer.entity.EntityRendererProvider
import net.minecraft.client.renderer.entity.state.EntityRenderState
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.world.phys.Vec3

class LightPulseRenderState : EntityRenderState() {
    var along: Vec3 = Vec3(0.0, 1.0, 0.0)
    var colour: Rgba = Rgba.of(-1)
}

/** Whoever is riding a laser, as everyone else sees them ([BeamDrawing.submitPulse]). Their own body is not drawn. */
class LightPulseRenderer(context: EntityRendererProvider.Context) :
    EntityRenderer<LightPulse, LightPulseRenderState>(context) {

    override fun createRenderState() = LightPulseRenderState()

    /** Never to whoever is looking out from inside it. */
    override fun shouldRender(
        entity: LightPulse, culler: Frustum, camX: Double, camY: Double, camZ: Double, partialTicks: Float,
    ): Boolean {
        val minecraft = Minecraft.getInstance()
        val isLookedOutOf = minecraft.options.cameraType.isFirstPerson && minecraft.cameraEntity?.vehicle === entity
        return !isLookedOutOf && super.shouldRender(entity, culler, camX, camY, camZ, partialTicks)
    }

    override fun extractRenderState(entity: LightPulse, state: LightPulseRenderState, partialTicks: Float) {
        super.extractRenderState(entity, state, partialTicks)
        val moved = entity.position().subtract(entity.xo, entity.yo, entity.zo)
        // Held still, as while it waits for light, it lies the way it last went.
        if (moved.lengthSqr() > STILL) entity.lastMoved = moved.normalize()
        state.along = entity.lastMoved
        state.colour = Rgba.of(entity.colour)
    }

    override fun submit(
        state: LightPulseRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState,
    ) {
        val cameraFromIt = camera.pos.subtract(state.x, state.y, state.z)
        BeamDrawing.submitPulse(poseStack, collector, state.along, state.colour, cameraFromIt)
    }

    private companion object {
        const val STILL = 1.0e-4
    }
}
