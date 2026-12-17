package co.voik.agesandtheart.client

import co.voik.agesandtheart.optics.LightPulse
import co.voik.ephemeris.Rgba
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.entity.EntityRenderer
import net.minecraft.client.renderer.entity.EntityRendererProvider
import net.minecraft.client.renderer.entity.state.EntityRenderState
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3

class LightPulseRenderState : EntityRenderState() {
    var along: Vec3 = Vec3(0.0, 1.0, 0.0)
    var colour: Rgba = Rgba.of(-1)

    /** The conduits whoever looks out from it is inside of, or none. */
    var conduitsAround: List<InsideConduits.Within> = emptyList()

    /** How much of its brightness it is drawn with: little to whoever looks out from it within a conduit. */
    var kept: Float = 1f

    /** Where light divides ahead of its rider, from here, and the way they would take there; null for anyone else. */
    var wayAhead: Pair<Vec3, Direction>? = null
}

/**
 * Whoever is riding a laser, as they are seen ([BeamDrawing.submitPulse]), and for the rider looking out from it the
 * inside of the conduits they go through ([InsideConduits]), and the way they would take where light next divides,
 * brightening as they near it ([BeamDrawing.submitWayAhead]). Their own body is not drawn.
 */
class LightPulseRenderer(context: EntityRendererProvider.Context) :
    EntityRenderer<LightPulse, LightPulseRenderState>(context) {

    override fun createRenderState() = LightPulseRenderState()

    override fun extractRenderState(entity: LightPulse, state: LightPulseRenderState, partialTicks: Float) {
        super.extractRenderState(entity, state, partialTicks)
        val moved = entity.position().subtract(entity.xo, entity.yo, entity.zo)
        // Held still, as while it waits for light, it lies the way it last went.
        if (moved.lengthSqr() > STILL) entity.lastMoved = moved.normalize()
        state.along = entity.lastMoved
        state.colour = Rgba.of(entity.colour)
        val minecraft = Minecraft.getInstance()
        val rider = minecraft.cameraEntity?.takeIf { it.vehicle === entity }
        val here = entity.getPosition(partialTicks)
        state.wayAhead = rider?.getViewVector(partialTicks)?.let(entity::wayAhead)
            ?.let { (at, way) -> Vec3.atCenterOf(at).subtract(here) to way }
        val isLookedOutOf = minecraft.options.cameraType.isFirstPerson && rider != null
        val isWithinAConduit = isLookedOutOf && InsideConduits.lookedOutOf(partialTicks) != null
        state.kept = if (isWithinAConduit) InsideConduits.LIGHT_KEPT_FROM_WITHIN else 1f
        state.conduitsAround = if (isLookedOutOf) InsideConduits.around(entity.level(), here) else emptyList()
    }

    override fun submit(
        state: LightPulseRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState,
    ) {
        InsideConduits.submit(poseStack, collector, state.conduitsAround, state.colour)
        val cameraFromIt = camera.pos.subtract(state.x, state.y, state.z)
        BeamDrawing.submitPulse(poseStack, collector, state.along, state.colour, cameraFromIt, state.kept)
        state.wayAhead?.let { (at, way) -> BeamDrawing.submitWayAhead(poseStack, collector, at, way, state.colour, cameraFromIt) }
    }

    private companion object {
        const val STILL = 1.0e-4
    }
}
