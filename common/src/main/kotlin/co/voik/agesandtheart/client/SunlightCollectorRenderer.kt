package co.voik.agesandtheart.client

import co.voik.agesandtheart.optics.CollectorMotion
import co.voik.agesandtheart.optics.CollectorPiece
import co.voik.agesandtheart.optics.DishPose
import co.voik.agesandtheart.optics.SunlightCollectorBlock
import co.voik.agesandtheart.optics.SunlightCollectorBlockEntity
import co.voik.ephemeris.client.SkyPainter
import co.voik.ephemeris.sky.BodyReading
import co.voik.ephemeris.sky.LevelLooks
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.block.BlockModelRenderState
import net.minecraft.client.renderer.block.BlockModelResolver
import net.minecraft.client.renderer.block.model.BlockDisplayContext
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.client.renderer.feature.ModelFeatureRenderer
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.world.attribute.EnvironmentAttributes
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import org.joml.Quaternionf
import org.joml.Vector3f

class SunlightCollectorRenderState : BeamRenderState() {
    val focuser = BlockModelRenderState()
    val neck = BlockModelRenderState()
    val centre = BlockModelRenderState()
    val leaf = BlockModelRenderState()
    var focuserYaw = 0f
    var dish = DishPose(0f, 0f, 0f, emptyList())
}

/**
 * A collector's diffuse beam, its focuser turning to the output face, and its neck and dish ([CollectorMotion]) turned
 * about the vertical toward the sun it follows ([SunTracking]), the dish tilted on top of the neck: the centre and its
 * leaves, drawn flat, each leaf where it has slid and swung to and inclined; the neck and dish sunk into the base at
 * rest. It unfolds and folds as the server opens and closes it ([SunlightCollectorBlockEntity.isOpen]).
 */
class SunlightCollectorRenderer(context: BlockEntityRendererProvider.Context) :
    BlockEntityRenderer<SunlightCollectorBlockEntity, SunlightCollectorRenderState>, RendersBeyondItsBlock {

    private val blockModels: BlockModelResolver = context.blockModelResolver()

    override fun createRenderState(): SunlightCollectorRenderState = SunlightCollectorRenderState()

    override fun extractRenderState(
        collectorEntity: SunlightCollectorBlockEntity,
        state: SunlightCollectorRenderState,
        partialTicks: Float,
        cameraPosition: Vec3,
        breakProgress: ModelFeatureRenderer.CrumblingOverlay?,
    ) {
        super.extractRenderState(collectorEntity, state, partialTicks, cameraPosition, breakProgress)
        BeamDrawing.extract(collectorEntity, collectorEntity.level, state, partialTicks)
        val blockState = collectorEntity.blockState
        fun piece(piece: CollectorPiece) = blockState.setValue(SunlightCollectorBlock.PIECE, piece)
        blockModels.update(state.focuser, piece(CollectorPiece.FOCUSER), FOCUSER)
        blockModels.update(state.neck, piece(CollectorPiece.NECK), NECK)
        blockModels.update(state.centre, piece(CollectorPiece.CENTRE), CENTRE)
        blockModels.update(state.leaf, piece(CollectorPiece.LEAF), LEAF)
        val now = System.nanoTime()
        val motion = collectorEntity.motion
        state.focuserYaw = motion.focuserYawNow(blockState.getValue(SunlightCollectorBlock.FACING), now)
        val level = collectorEntity.level as? ClientLevel
        val sun = level?.let { SunTracking.followedSun(it, partialTicks) }
        val isJustPlaced = level?.let { collectorEntity.wasJustPlaced(it.gameTime) } == true
        state.dish = motion.dishNow(sun, now, isJustPlaced, collectorEntity.isOpen)
        if (level != null) CollectorSounds.heard(collectorEntity, state.dish, level)
    }

    override fun submit(state: SunlightCollectorRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        BeamDrawing.submit(state, poseStack, collector, camera.pos)
        fun draw(model: BlockModelRenderState) =
            model.submit(poseStack, collector, state.lightCoords, OverlayTexture.NO_OVERLAY, NO_OUTLINE)

        submitTurnedAboutTheMiddle(state.focuser, state.focuserYaw, poseStack, ::draw)
        val sunkBy = (1f - state.dish.neckRisen) * NECK_SINK
        poseStack.pushPose()
        poseStack.translate(0f, -sunkBy, 0f)
        submitTurnedAboutTheMiddle(state.neck, state.dish.yaw, poseStack, ::draw)
        poseStack.translate(DISH_PIVOT_X, DISH_PIVOT_Y - DISH_SEATING, DISH_PIVOT_Z)
        poseStack.rotate(Quaternionf().rotationY(state.dish.yaw).rotateX(-state.dish.tilt))
        poseStack.pushPose()
        poseStack.translate(-DISH_PIVOT_X, -DISH_PIVOT_Y, -DISH_PIVOT_Z)
        draw(state.centre)
        poseStack.popPose()
        state.dish.leaves.forEachIndexed { unfoldedBefore, leaf ->
            if (leaf.isStowed) return@forEachIndexed
            poseStack.pushPose()
            poseStack.rotate(Quaternionf().rotationY(leaf.swing).rotateX(-CollectorMotion.LEAF_INCLINE * leaf.inclined))
            val stowedBy = (1f - leaf.slidOut) * STOWED_SHIFT
            val stackedAt = (MIDDLE_OF_THE_STACK - unfoldedBefore) * LEAF_STACKING
            val liftedBy = (1f - leaf.inclined) * (FLAT_LIFT + stackedAt)
            poseStack.translate(-DISH_PIVOT_X, -DISH_PIVOT_Y + liftedBy, -DISH_PIVOT_Z - stowedBy)
            draw(state.leaf)
            poseStack.popPose()
        }
        poseStack.popPose()
    }

    private fun submitTurnedAboutTheMiddle(
        model: BlockModelRenderState,
        yaw: Float,
        poseStack: PoseStack,
        draw: (BlockModelRenderState) -> Unit,
    ) {
        poseStack.pushPose()
        poseStack.translate(MIDDLE, 0f, MIDDLE)
        poseStack.rotate(Quaternionf().rotationY(yaw))
        poseStack.translate(-MIDDLE, 0f, -MIDDLE)
        draw(model)
        poseStack.popPose()
    }

    /** Its diffuse beam reaches past its block, and the dish spreads out of it. */
    override fun shouldRenderOffScreen(): Boolean = true

    override fun getViewDistance(): Int = BeamReach.viewDistance()

    override fun renderBounds(blockEntity: BlockEntity): AABB = BeamReach.boundsAround(blockEntity)

    private companion object {
        const val MIDDLE = 0.5f
        const val PIXEL = 1f / 16f

        /** Where the dish tilts about, on top of the neck, in blocks; the leaves are modelled about it. */
        const val DISH_PIVOT_X = 8f * PIXEL
        const val DISH_PIVOT_Y = 29.93232f * PIXEL
        const val DISH_PIVOT_Z = 8f * PIXEL

        /** How far the dish is drawn below where it is modelled, so that lying flat its centre rests on the neck. */
        const val DISH_SEATING = 0.5f * PIXEL

        /**
         * How far a leaf is drawn in from where it is modelled, stowed: its outer edge (18.24 pixels out from the
         * pivot) in to the centre's (7 pixels out), so it lies under the centre.
         */
        const val STOWED_SHIFT = 11.24106f * PIXEL

        /**
         * How far a leaf is drawn up from where it is modelled while flat, into the middle of the centre's thickness: the
         * centre's middle (30 pixels up) less the leaf's (27.1); inclining lowers it to where it is modelled.
         */
        const val FLAT_LIFT = 2.90008f * PIXEL

        /** How far the neck sinks into the base at rest, carrying the dish: until its foot meets the bottom of the block. */
        const val NECK_SINK = 12f * PIXEL

        /** How far below the one unfolded before it each flat leaf lies, so leaves overlapping do not flicker. */
        const val LEAF_STACKING = 0.1f * PIXEL

        /** Halfway down the eight leaves' stack, which is the middle of the centre. */
        const val MIDDLE_OF_THE_STACK = 3.5f
        const val NO_OUTLINE = 0
        val FOCUSER: BlockDisplayContext = BlockDisplayContext.create()
        val NECK: BlockDisplayContext = BlockDisplayContext.create()
        val CENTRE: BlockDisplayContext = BlockDisplayContext.create()
        val LEAF: BlockDisplayContext = BlockDisplayContext.create()
    }
}

/**
 * The sun a collector's dish follows: the level's primary sun while it is up, otherwise the brightest of those up (the
 * least dimmed, then the highest), and in a level with vanilla's sky, vanilla's sun.
 */
object SunTracking {
    private const val DEGREES_TO_RADIANS = (Math.PI / 180.0).toFloat()

    /** The direction toward the followed sun, or null while none is up. */
    fun followedSun(level: ClientLevel, partialTicks: Float): Vector3f? {
        if (!level.dimensionType().hasSkyLight()) return null
        val probe = Minecraft.getInstance().gameRenderer.mainCamera().attributeProbe()
        val sunAngle = probe.getValue(EnvironmentAttributes.SUN_ANGLE, partialTicks) * DEGREES_TO_RADIANS
        val moonAngle = probe.getValue(EnvironmentAttributes.MOON_ANGLE, partialTicks) * DEGREES_TO_RADIANS
        val look = LevelLooks.of(level.dimension())
        if (look == null || look.sky.isOrdinary) return vanillasSun(sunAngle).takeIf { it.y > 0f }
        val clock = level.defaultClockTime
        val reading = look.readAt(clock)
        val primary = reading.primaryUnder(look.rules)?.takeIf { it.isSun && it.isUp }
        val brightest = reading.suns.filter { it.isUp }
            .sortedWith(compareBy<BodyReading> { it.body.dimming }.thenByDescending { it.altitudeDegrees })
            .firstOrNull()
        val followed = primary ?: brightest ?: return null
        return SkyPainter.directionOf(followed.body, clock, sunAngle, moonAngle)
    }

    /** Where vanilla's sky renderer draws its sun at [sunAngle], in radians. */
    private fun vanillasSun(sunAngle: Float): Vector3f =
        Quaternionf().rotateY(-Math.PI.toFloat() / 2f).rotateX(sunAngle).transform(Vector3f(0f, 1f, 0f))
}
