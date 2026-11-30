package co.voik.agesandtheart.client

import co.voik.agesandtheart.content.AgeContent
import co.voik.agesandtheart.content.AstriteGolem
import co.voik.agesandtheart.content.RimeColour
import co.voik.ephemeris.Rgba
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import net.minecraft.client.model.animal.golem.IronGolemModel
import net.minecraft.client.model.geom.ModelLayers
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.entity.EntityRendererProvider
import net.minecraft.client.renderer.entity.MobRenderer
import net.minecraft.client.renderer.entity.RenderLayerParent
import net.minecraft.client.renderer.entity.layers.RenderLayer
import net.minecraft.client.renderer.entity.state.IronGolemRenderState
import net.minecraft.client.renderer.item.ItemStackRenderState
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.resources.Identifier
import net.minecraft.util.ARGB
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

class AstriteGolemRenderState : IronGolemRenderState() {
    /** How full its charge is, from 0 to 1. */
    var chargeShown: Float = 1f

    /** Its shots, each from and to, from the pose's origin at its feet, while they are shown, and their colour. */
    var shots: List<Pair<Vec3, Vec3>> = emptyList()
    var shotColour: Rgba = Rgba.WHITE
    var animationTime: Float = 0f

    /** The weapon or tool it was given, in its right hand. */
    val heldItem = ItemStackRenderState()
}

/**
 * The golem, drawn as an iron one in a violet cast that dims as its charge runs down, and its lasers while shots are
 * shown: astrite's violet while its charge is plain, or else its charge's colour.
 *
 * **Vanilla's model and vanilla's texture**, which is the same bargain the rime crystal's tint and the
 * skates' leather make: it references Mojang's art rather than shipping any, and the asset pass will give
 * this its own. The tint is what keeps it from reading as an ordinary iron golem in the meantime.
 *
 * The state has to be `IronGolemRenderState` because the model is written against one; the flower and the
 * crackiness on it are simply left alone, this golem having neither.
 *
 * **Culled with its target**, as a guardian is with its beam: while a shot is shown its box for culling reaches the
 * target, so the laser is drawn while any of it is in view, the golem off screen or not.
 */
class AstriteGolemRenderer(context: EntityRendererProvider.Context) :
    MobRenderer<AstriteGolem, AstriteGolemRenderState, IronGolemModel>(
        context,
        IronGolemModel(context.bakeLayer(ModelLayers.IRON_GOLEM)),
        SHADOW,
    ) {

    init {
        addLayer(HeldInItsHand(this))
    }

    override fun createRenderState(): AstriteGolemRenderState = AstriteGolemRenderState()

    override fun extractRenderState(golem: AstriteGolem, state: AstriteGolemRenderState, partialTicks: Float) {
        super.extractRenderState(golem, state, partialTicks)
        state.chargeShown = golem.charge.toFloat() / golem.capacity
        state.animationTime = golem.tickCount + partialTicks
        itemModelResolver.updateForLiving(state.heldItem, golem.mainHandItem, ItemDisplayContext.THIRD_PERSON_RIGHT_HAND, golem)
        val colour = golem.chargeColour
        state.shotColour = if (colour == RimeColour.WHITE) LASER_COLOUR else Rgba.of(ARGB.opaque(colour.tint))
        val feet = golem.getPosition(partialTicks)
        state.shots = golem.shownShots.map { (from, to) ->
            val leaving = if (from === golem) Vec3(0.0, golem.bbHeight * FIRES_FROM_UP_THE_BODY, 0.0)
            else from.getPosition(partialTicks).add(0.0, from.bbHeight * HITS_UP_THE_BODY, 0.0).subtract(feet)
            leaving to to.getPosition(partialTicks).add(0.0, to.bbHeight * HITS_UP_THE_BODY, 0.0).subtract(feet)
        }
    }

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

    override fun getTextureLocation(state: AstriteGolemRenderState): Identifier = BORROWED

    override fun getModelTint(state: AstriteGolemRenderState): Int = DRAINED.lerp(ASTRITE, state.chargeShown).packed()

    companion object {
        private val BORROWED: Identifier = Identifier.withDefaultNamespace("textures/entity/iron_golem/iron_golem.png")

        /**
         * A violet a shade deeper than [co.voik.agesandtheart.content.AgeContent.ASTRITE_TINT], opaque, as an
         * ARGB tint over the borrowed texture.
         */
        private val ASTRITE = Rgba.of(0xFF8C5CFF.toInt())

        /** Its cast with no charge left: the violet nearly gone to grey. */
        private val DRAINED = Rgba.of(0xFF5A5068.toInt())

        private val LASER_COLOUR = Rgba.of(AgeContent.ASTRITE_TINT)
        private const val FIRES_FROM_UP_THE_BODY = 0.75
        private const val HITS_UP_THE_BODY = 0.5

        private const val SHADOW = 0.7f
    }
}

/**
 * What the golem was given, in its right hand: held as a player holds an item, at the end of the golem's longer arm, so
 * it swings with the arm.
 */
private class HeldInItsHand(parent: RenderLayerParent<AstriteGolemRenderState, IronGolemModel>) :
    RenderLayer<AstriteGolemRenderState, IronGolemModel>(parent) {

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
        parentModel.flowerHoldingArm.translateAndRotate(poseStack)
        poseStack.translate(TO_A_PLAYERS_SHOULDER_X, TO_A_PLAYERS_SHOULDER_Y, 0f)
        poseStack.rotateDegrees(Axis.XP, -90f)
        poseStack.rotateDegrees(Axis.YP, 180f)
        poseStack.translate(IN_THE_HAND_X, IN_THE_HAND_Y, IN_THE_HAND_Z)
        state.heldItem.submit(poseStack, collector, lightCoords, OverlayTexture.NO_OVERLAY, state.outlineColor)
        poseStack.popPose()
    }

    private companion object {
        /**
         * From the golem's shoulder to where a player's would be for a hand at the golem's fist: the arm's centre is ten
         * pixels further out than a player's, and its fist 17.5 further down.
         */
        const val TO_A_PLAYERS_SHOULDER_X = -10f / 16f
        const val TO_A_PLAYERS_SHOULDER_Y = 17.5f / 16f

        /** `ItemInHandLayer`'s own offsets from a player's shoulder to the item in their right hand. */
        const val IN_THE_HAND_X = 1f / 16f
        const val IN_THE_HAND_Y = 2f / 16f
        const val IN_THE_HAND_Z = -10f / 16f
    }
}
