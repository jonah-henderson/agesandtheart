package co.voik.agesandtheart.client

import co.voik.ephemeris.Rgba
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.block.MovingBlockRenderState
import net.minecraft.client.renderer.culling.Frustum
import net.minecraft.client.renderer.entity.EntityRenderer
import net.minecraft.client.renderer.entity.EntityRendererProvider
import net.minecraft.client.renderer.entity.state.EntityRenderState
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3

/** What the renderer needs of a lump of molten rock, taken off it before drawing. */
class MoltenLumpRenderState : EntityRenderState() {
    val block = MovingBlockRenderState()

    /** How far it moved over the last tick, which is what a streak is laid along. */
    var travel: Vec3 = Vec3.ZERO

    /** The light it burns with, or null for a lump that carries none. */
    var burn: Rgba? = null

    /** How hot it still looks, `0..1`. */
    var heat: Float = 0.0f

    /** How much bigger than its renderer's own size it is drawn. */
    var sized: Float = 1.0f

    /** How far it rides up or down where it floats, a blow's wobble, its sway afloat, and its cracks. */
    var bob: Double = 0.0
    var wobble: Wobble = Wobble.STILL
    var sway: Wobble = Wobble.STILL
    var crackStage: Int = Cracks.NONE
}

/**
 * How hot a lump still looks, from how fast it is still going.
 *
 * **Speed stands in for heat**, which costs nothing and is right about both ends: a body crossing the sky
 * is at its brightest, and one that has ploughed into a pond and is bobbing there has gone out. It also
 * means the cooling needs no clock and nothing sent — the thing that fades is the thing that slows.
 */
private fun heatOf(travel: Vec3): Float =
    (travel.length() / MoltenLumpRenderer.GLOWS_AT).toFloat().coerceIn(0.0f, 1.0f)

/**
 * A lump of rock in flight, drawn as the block it is.
 *
 * **Vanilla's moving-block submission rather than a model of ours**, which is the same bargain the rime
 * crystal's tint makes: magma is already a block that reads as molten at a distance, and drawing it costs
 * nothing but the state it is drawn from.
 *
 * A bomb, one of the gobbets it throws off and a meteor differ in [scale], in the [block] they are made of
 * and in what light each one burns with ([burnOf]) — three parameters rather than three renderers.
 */
open class MoltenLumpRenderer<T : Entity>(
    context: EntityRendererProvider.Context,
    private val scale: Float,
    private val block: Block = Blocks.MAGMA_BLOCK,
    private val burnOf: (T) -> Rgba? = { null },
    /** How hot one looks, given how hot its speed says: a caught meteor only ever cools. */
    private val heatFor: (T, Float) -> Float = { _, bySpeed -> bySpeed },
    /** How many times the usual length its streak is drawn. */
    private val streakStretch: Double = 1.0,
    /** Whether it is drawn as itself at all, where something else stands in for it for a while. */
    private val isShown: (T) -> Boolean = { true },
    /** How big its bloom is, against the usual for its size. */
    private val bloomStretch: Double = 1.0,
    /** How it is posed beyond its block: its size, bob, wobble, sway and cracks. */
    private val posing: (T, MoltenLumpRenderState, Float) -> Unit = { _, _, _ -> },
) : EntityRenderer<T, MoltenLumpRenderState>(context) {

    override fun shouldRender(entity: T, frustum: Frustum, x: Double, y: Double, z: Double, partialTick: Float): Boolean =
        isShown(entity) && super.shouldRender(entity, frustum, x, y, z, partialTick)

    override fun createRenderState() = MoltenLumpRenderState()

    override fun extractRenderState(entity: T, state: MoltenLumpRenderState, partialTicks: Float) {
        super.extractRenderState(entity, state, partialTicks)
        val at = BlockPos.containing(entity.x, entity.boundingBox.maxY, entity.z)
        state.block.randomSeedPos = at
        state.block.blockPos = at
        state.block.blockState = block.defaultBlockState()
        // Where it actually went rather than its velocity, so a streak is drawn off movement a viewer can
        // see: a client that is lerping an entity rather than integrating it still moves it.
        state.travel = Vec3(entity.x - entity.xOld, entity.y - entity.yOld, entity.z - entity.zOld)
        state.burn = burnOf(entity)
        state.heat = heatFor(entity, heatOf(state.travel))
        posing(entity, state, partialTicks)
        val level = entity.level()
        if (level is ClientLevel) {
            state.block.biome = level.getBiome(at)
            state.block.cardinalLighting = level.cardinalLighting()
            state.block.lightEngine = level.lightEngine
        }
    }

    override fun submit(
        state: MoltenLumpRenderState,
        poseStack: PoseStack,
        collector: SubmitNodeCollector,
        camera: CameraRenderState,
    ) {
        poseStack.pushPose()
        // Tipped about its middle, which is the entity's.
        poseStack.translate(0.0, state.bob, 0.0)
        state.sway.apply(poseStack)
        state.wobble.apply(poseStack)
        // Scaled first, so the centring below happens in the scaled frame — a block model starts at its
        // own corner, and half of it is half of whatever size it has been drawn at.
        val drawnAt = scale * state.sized
        poseStack.scale(drawnAt, drawnAt, drawnAt)
        poseStack.translate(-HALF_BLOCK, -HALF_BLOCK, -HALF_BLOCK)
        collector.submitMovingBlock(poseStack, state.block, NO_OUTLINE)
        Cracks.submit(poseStack, collector, state.crackStage)
        poseStack.popPose()
        state.burn?.let { submitBurning(state, poseStack, collector, camera, it) }
        super.submit(state, poseStack, collector, camera)
    }

    /**
     * The light one of these carries: a bloom around it and a streak behind it.
     *
     * **Drawn geometry rather than particles**, because a trail made of sprites is a line of dots at these
     * speeds however many are thrown, and cannot glow at all — an ordinary particle blends with the sky
     * where a meteor has to be brighter than it (Jonah, walked).
     */
    private fun submitBurning(
        state: MoltenLumpRenderState,
        poseStack: PoseStack,
        collector: SubmitNodeCollector,
        camera: CameraRenderState,
        colour: Rgba,
    ) {
        val heat = state.heat
        if (heat <= GONE_OUT) return
        val towardCamera = camera.pos.subtract(state.x, state.y, state.z)
        val burning = colour.copy(alpha = colour.alpha * heat)
        val drawnAt = scale * state.sized
        val isThroughWater = WaterSurface.isBetween(camera.pos, Vec3(state.x, state.y, state.z))
        val drawnOn = if (isThroughWater) AgeRenderTypes.addedLight else AgeRenderTypes.addedLightOverWater
        AddedLight.halo(collector, poseStack, towardCamera, burning, drawnAt * BLOOM_ACROSS * bloomStretch, drawnOn)
        AddedLight.streak(collector, poseStack, state.travel.scale(streakStretch), towardCamera, burning, drawnAt * STREAK_ACROSS, drawnOn)
    }

    companion object {
        /** Nothing here is outlined; 26.2 asks every submitted block to say so. */
        const val NO_OUTLINE = 0

        private const val HALF_BLOCK = 0.5

        /** The bloom and the head of the streak, as multiples of how big the lump is drawn. */
        const val BLOOM_ACROSS = 1.1
        const val STREAK_ACROSS = 0.55

        /** How fast a lump has to be going to be at its brightest, in blocks a tick. */
        const val GLOWS_AT = 3.0
        private const val GONE_OUT = 0.02f

        /** A bomb is a block of rock; a gobbet is a splash off one. */
        const val WHOLE_LUMP = 1.0f
        const val GOBBET = 0.4f

        /**
         * A meteor, drawn bigger than a gobbet and smaller than a bomb.
         *
         * **Sized against the light that announced it** rather than against its own hitbox: a walk read
         * the handover from sky to rock as a swap because the rock was much the smaller of the two, so
         * this came up as the sky came down and they meet in the middle.
         */
        const val METEOR = 0.75f

        /** A fragment of an asteroid's end, a great burning lump, and the fire it burns with. */
        const val EJECTA = 5.0f
        const val EJECTA_STREAK = 0.5
        const val EJECTA_BLOOM = 0.5
        val EJECTA_BURNS = Rgba(1.0f, 0.55f, 0.2f, 0.9f)
    }
}
