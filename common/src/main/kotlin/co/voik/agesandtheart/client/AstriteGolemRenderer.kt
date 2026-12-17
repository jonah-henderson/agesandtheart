package co.voik.agesandtheart.client

import co.voik.agesandtheart.content.AgeContent
import co.voik.agesandtheart.content.AstriteGolem
import co.voik.agesandtheart.content.RimeColour
import co.voik.ephemeris.Rgba
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.entity.EntityRendererProvider
import net.minecraft.client.renderer.entity.LivingEntityRenderer
import net.minecraft.client.renderer.entity.MobRenderer
import net.minecraft.client.renderer.entity.RenderLayerParent
import net.minecraft.client.renderer.entity.layers.RenderLayer
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState
import net.minecraft.client.renderer.item.ItemStackRenderState
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.resources.Identifier
import net.minecraft.util.ARGB
import net.minecraft.world.entity.AnimationState
import net.minecraft.world.entity.HumanoidArm
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

class AstriteGolemRenderState : LivingEntityRenderState() {
    /** How full its charge is, from 0 to 1. */
    var chargeShown: Float = 1f

    /** The colour of its charge lights and its face, and of its shots, which differ only while its charge is plain. */
    var lightColour: Rgba = Rgba.WHITE
    var shotColour: Rgba = Rgba.WHITE

    /** Its shots, each from and to, from the pose's origin at its feet, while they are shown. */
    var shots: List<Pair<Vec3, Vec3>> = emptyList()
    var animationTime: Float = 0f

    /** How it moves ([co.voik.agesandtheart.content.GolemMotion]). */
    var strides = 0f
    var moving = 0f
    var running = 0f
    var rested = 0f
    val striking = AnimationState()
    val firing = AnimationState()

    /** The weapon or tool it was given. */
    val heldItem = ItemStackRenderState()
}

/**
 * The golem, lit by its charge, and its lasers from its eye while shots are shown, both in its charge's colour. While
 * that is plain the lights are white and the lasers astrite's violet.
 *
 * **Culled with its target**, as a guardian is with its beam: while a shot is shown its box for culling reaches the
 * target, so the laser is drawn while any of it is in view, the golem off screen or not.
 */
class AstriteGolemRenderer(context: EntityRendererProvider.Context) :
    MobRenderer<AstriteGolem, AstriteGolemRenderState, AstriteGolemModel>(context, AstriteGolemModel.body(), SHADOW) {

    init {
        addLayer(ChargeLights(this))
        addLayer(FaceGlow(this))
        addLayer(HeldInItsHand(this))
    }

    override fun createRenderState(): AstriteGolemRenderState = AstriteGolemRenderState()

    override fun extractRenderState(golem: AstriteGolem, state: AstriteGolemRenderState, partialTicks: Float) {
        super.extractRenderState(golem, state, partialTicks)
        state.chargeShown = golem.charge.toFloat() / golem.capacity
        state.animationTime = golem.tickCount + partialTicks
        itemModelResolver.updateForLiving(state.heldItem, golem.mainHandItem, HOLDING, golem)
        val tint = golem.chargeColour.takeIf { it != RimeColour.WHITE }?.let { Rgba.of(ARGB.opaque(it.tint)) }
        state.lightColour = tint ?: Rgba.WHITE
        state.shotColour = tint ?: ASTRITE
        extractMotion(golem, state, partialTicks)
        val feet = golem.getPosition(partialTicks)
        state.shots = golem.shownShots.map { (from, to) ->
            val leaving = if (from === golem) eyeOf(golem, partialTicks)
            else from.getPosition(partialTicks).add(0.0, from.bbHeight * HITS_UP_THE_BODY, 0.0).subtract(feet)
            leaving to to.getPosition(partialTicks).add(0.0, to.bbHeight * HITS_UP_THE_BODY, 0.0).subtract(feet)
        }
    }

    private fun extractMotion(golem: AstriteGolem, state: AstriteGolemRenderState, partialTicks: Float) {
        val motion = golem.motion
        val isOnItsFeet = !golem.isPassenger && golem.isAlive
        state.strides = motion.strides(partialTicks)
        state.moving = if (isOnItsFeet) motion.moving(partialTicks) else 0f
        state.running = motion.running(partialTicks)
        state.rested = motion.rested(partialTicks)
        state.striking.copyFrom(motion.striking)
        state.firing.copyFrom(motion.firing)
    }

    /** The middle of its eye, from its feet, its head turned as it is. */
    private fun eyeOf(golem: AstriteGolem, partialTicks: Float): Vec3 =
        Vec3(0.0, NECK_UP, 0.0)
            .add(golem.getUpVector(partialTicks).scale(EYE_UP_THE_HEAD))
            .add(golem.getViewVector(partialTicks).scale(EYE_OUT_FRONT))
            .scale(golem.scale.toDouble())

    override fun submit(state: AstriteGolemRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        super.submit(state, poseStack, collector, camera)
        if (state.shots.isEmpty()) return
        val cameraFromFeet = camera.pos.subtract(state.x, state.y, state.z)
        for ((from, to) in state.shots) {
            BeamDrawing.submitLaser(
                poseStack, collector, from, to, state.shotColour, state.animationTime, cameraFromFeet,
            )
        }
    }

    override fun getBoundingBoxForCulling(golem: AstriteGolem, partialTicks: Float): AABB {
        val body = super.getBoundingBoxForCulling(golem, partialTicks)
        return golem.shownShots.fold(body) { box, (_, to) -> box.minmax(to.getInterpolatedBoundingBox(partialTicks)) }
    }

    override fun getTextureLocation(state: AstriteGolemRenderState): Identifier = AstriteGolemModel.TEXTURE

    companion object {
        private val ASTRITE = Rgba.of(AgeContent.ASTRITE_TINT)
        private val HOLDING =
            if (AstriteGolemModel.HOLDS_IN == HumanoidArm.LEFT) ItemDisplayContext.THIRD_PERSON_LEFT_HAND
            else ItemDisplayContext.THIRD_PERSON_RIGHT_HAND

        /** Where its head turns, above its feet, and its eye from there: up the head, and just clear of its face. */
        private const val NECK_UP = 41.0 / 16.0
        private const val EYE_UP_THE_HEAD = 5.0 / 16.0
        private const val EYE_OUT_FRONT = 5.5 / 16.0
        private const val HITS_UP_THE_BODY = 0.5

        private const val SHADOW = 0.7f
    }
}

/**
 * The lights that show its charge: dark glass, lit in its charge's colour from the lowest on its back up to its
 * shoulders as it fills, each brightening as its share does.
 */
private class ChargeLights(parent: RenderLayerParent<AstriteGolemRenderState, AstriteGolemModel>) :
    RenderLayer<AstriteGolemRenderState, AstriteGolemModel>(parent) {

    private val unlit = AstriteGolemModel.chargeLights()
    private val stages = List(AstriteGolemModel.CHARGE_STAGES) { AstriteGolemModel.chargeLights(stage = it + 1) }

    override fun submit(
        poseStack: PoseStack,
        collector: SubmitNodeCollector,
        lightCoords: Int,
        state: AstriteGolemRenderState,
        yRot: Float,
        xRot: Float,
    ) {
        if (state.isInvisible) return
        val overlay = LivingEntityRenderer.getOverlayCoords(state, 0f)
        collector.submitModel(
            unlit, state, poseStack, RenderTypes.entityCutout(AstriteGolemModel.TEXTURE), lightCoords, overlay,
            UNLIT, null, state.outlineColor,
        )
        stages.forEachIndexed { stage, lights ->
            val lit = (state.chargeShown * stages.size - stage).coerceIn(0f, 1f)
            if (lit <= 0f) return@forEachIndexed
            collector.order(1).submitModel(
                lights, state, poseStack, RenderTypes.eyes(AstriteGolemModel.TEXTURE), lightCoords, OverlayTexture.NO_OVERLAY,
                state.lightColour.copy(alpha = lit).packed(), null, state.outlineColor,
            )
        }
    }

    private companion object {
        const val UNLIT = 0xFF2A2030.toInt()
    }
}

/** The light of its face, in its charge's colour, going out as it settles to rest. */
private class FaceGlow(parent: RenderLayerParent<AstriteGolemRenderState, AstriteGolemModel>) :
    RenderLayer<AstriteGolemRenderState, AstriteGolemModel>(parent) {

    private val head = AstriteGolemModel.head()

    override fun submit(
        poseStack: PoseStack,
        collector: SubmitNodeCollector,
        lightCoords: Int,
        state: AstriteGolemRenderState,
        yRot: Float,
        xRot: Float,
    ) {
        val lit = 1f - state.rested
        if (state.isInvisible || lit <= 0f) return
        collector.order(1).submitModel(
            head, state, poseStack, RenderTypes.eyes(AstriteGolemModel.GLOW_TEXTURE), lightCoords, OverlayTexture.NO_OVERLAY,
            state.lightColour.copy(alpha = lit).packed(), null, state.outlineColor,
        )
    }
}

/** What the golem was given, where its hand closes, so it swings with the arm. */
private class HeldInItsHand(parent: RenderLayerParent<AstriteGolemRenderState, AstriteGolemModel>) :
    RenderLayer<AstriteGolemRenderState, AstriteGolemModel>(parent) {

    override fun submit(
        poseStack: PoseStack,
        collector: SubmitNodeCollector,
        lightCoords: Int,
        state: AstriteGolemRenderState,
        yRot: Float,
        xRot: Float,
    ) {
        if (state.heldItem.isEmpty) return
        poseStack.pushPose()
        parentModel.translateToGrasp(poseStack)
        // As vanilla turns an item into a player's hand.
        poseStack.rotateDegrees(Axis.XP, -90f)
        poseStack.rotateDegrees(Axis.YP, 180f)
        state.heldItem.submit(poseStack, collector, lightCoords, OverlayTexture.NO_OVERLAY, state.outlineColor)
        poseStack.popPose()
    }
}
