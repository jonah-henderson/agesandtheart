package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.body.CarriedBlocks
import co.voik.agesandtheart.locomotion.LocomotionContent
import co.voik.agesandtheart.locomotion.TrackAnchorBlockEntity
import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.CarDoors
import com.google.common.collect.MapMaker
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import org.slf4j.LoggerFactory
import java.util.WeakHashMap

/**
 * Block entities for blocks that do not stand in the world themselves, a moving car's and the one an anchor carries, built
 * on the client from what they held so that the blocks drawn by their own renderers, a chest or a sign's words, are drawn
 * too. Each is built once and kept with what it was built from, a car's for as long as the car goes on being drawn, so that a
 * door worked on board moves as it does in the world ([tick]). A moving car's is moved to where it is in the world as it is
 * drawn ([moveTo]), since some renderers, Create's among them, light what they draw by the block entity's own position.
 */
object DetachedBlockEntities {
    private val LOG = LoggerFactory.getLogger(DetachedBlockEntities::class.java)

    private class OfACar(val level: ClientLevel, val byCell: Map<BlockPos, BlockEntity>, var drawnAt: Long) {
        fun isStillDrawnAt(time: Long): Boolean = time - drawnAt in 0..KEPT_UNDRAWN_FOR
    }

    /** By what a body's block entities hold, the very same map, which a body keeps as its doors are worked. */
    private val ofCars: MutableMap<Map<BlockPos, CompoundTag>, OfACar> = MapMaker().weakKeys().makeMap()

    private class Carried(val state: BlockState, val data: CompoundTag?, val blockEntity: BlockEntity?)

    private val ofAnchors = WeakHashMap<TrackAnchorBlockEntity, Carried>()

    /** Blocks drawn by a renderer of their own besides their model, whose renderers draw a car's panels themselves left out. */
    private fun isDrawnByARenderer(blockEntity: BlockEntity): Boolean {
        val isACarsPanel = blockEntity.type == LocomotionContent.INSTRUMENT_PANEL_ENTITY
        return !isACarsPanel && Minecraft.getInstance().blockEntityRenderDispatcher.getRenderer<BlockEntity, BlockEntityRenderState>(blockEntity) != null
    }

    /** [body]'s block entities that have a renderer, by cell. */
    fun of(body: CarBody, level: ClientLevel): Map<BlockPos, BlockEntity> {
        if (body.blockEntities.isEmpty()) return emptyMap()
        val kept = ofCars[body.blockEntities]?.takeIf { it.level === level && it.isStillDrawnAt(level.gameTime) }
        val ofThisCar = kept ?: OfACar(level, builtFor(body, level), level.gameTime).also { ofCars[body.blockEntities] = it }
        ofThisCar.drawnAt = level.gameTime
        for ((cell, blockEntity) in ofThisCar.byCell) {
            val state = body.blocks[cell] ?: continue
            @Suppress("DEPRECATION") // As a chunk does when a block changes and its block entity stays.
            if (blockEntity.blockState != state) blockEntity.setBlockState(state)
        }
        return ofThisCar.byCell
    }

    private fun builtFor(body: CarBody, level: ClientLevel): Map<BlockPos, BlockEntity> =
        body.blockEntities.mapNotNull { (cell, data) ->
            val state = body.blocks[cell] ?: return@mapNotNull null
            built(cell, state, data, level)?.let { cell to it }
        }.toMap()

    /** Moves on the doors of every car being drawn. Only its doors: anything else might act on the world it is not in. */
    fun tick(minecraft: Minecraft) {
        val level = minecraft.level ?: return
        if (minecraft.isPaused) return
        for (car in ofCars.values) {
            if (car.level !== level || !car.isStillDrawnAt(level.gameTime)) continue
            car.byCell.values.filter { CarDoors.isADoor(it.blockState) }.forEach { tickDoor(it, level) }
        }
    }

    private fun tickDoor(door: BlockEntity, level: ClientLevel) {
        if (door.type in unmoving) return
        @Suppress("UNCHECKED_CAST") // A block entity's type is always the type of its own class.
        val type = door.type as BlockEntityType<BlockEntity>
        try {
            door.blockState.getTicker(level, type)?.tick(level, door.blockPos, door.blockState, door)
        } catch (failure: RuntimeException) {
            unmoving += door.type
            LOG.warn("A detached {} cannot be moved on", door.type, failure)
        }
    }

    /** The block entity of the block [anchor] carries, as its clients were told of it, if it has a renderer. */
    fun carriedBy(anchor: TrackAnchorBlockEntity, level: ClientLevel): BlockEntity? {
        val state = anchor.carried ?: return null
        val data = anchor.carriedShown
        val kept = ofAnchors[anchor]
        if (kept != null && kept.state == state && kept.data == data) return kept.blockEntity
        val blockEntity = built(anchor.blockPos, state, data ?: CompoundTag(), level)
        ofAnchors[anchor] = Carried(state, data, blockEntity)
        return blockEntity
    }

    private fun built(position: BlockPos, state: BlockState, data: CompoundTag, level: ClientLevel): BlockEntity? {
        if (!state.hasBlockEntity()) return null
        val blockEntity = CarriedBlocks.blockEntityOf(state, data, position, level.registryAccess()) ?: return null
        blockEntity.setLevel(level)
        return blockEntity.takeIf(::isDrawnByARenderer)
    }

    /** Has [blockEntity], one of [of]'s, stand at [position] in the world. */
    fun moveTo(blockEntity: BlockEntity, position: BlockPos) {
        blockEntity.worldPosition = position
    }

    /** What [blockEntity]'s renderer would draw now, lit by [light]; null where it draws nothing or cannot be asked. */
    fun extracted(blockEntity: BlockEntity, light: Int, partialTicks: Float): BlockEntityRenderState? {
        val minecraft = Minecraft.getInstance()
        val renderer = minecraft.blockEntityRenderDispatcher.getRenderer<BlockEntity, BlockEntityRenderState>(blockEntity) ?: return null
        return try {
            val state = renderer.createRenderState()
            renderer.extractRenderState(blockEntity, state, partialTicks, minecraft.gameRenderer.mainCamera().position(), null)
            state.lightCoords = light
            state
        } catch (failure: RuntimeException) {
            LOG.debug("A detached {} could not be drawn", blockEntity.type, failure)
            null
        }
    }

    /** Kinds of block entity whose renderers failed for one standing apart from the world, which are left undrawn. */
    private val undrawable = mutableSetOf<BlockEntityType<*>>()

    /** Kinds of door that failed to tick apart from the world, which are left to open and shut at once. */
    private val unmoving = mutableSetOf<BlockEntityType<*>>()

    /** How long a car may go undrawn, in ticks, before its block entities are built afresh, standing as its blocks then say. */
    private const val KEPT_UNDRAWN_FOR = 10L

    /** On a stack of its own, so that a renderer failing partway leaves [poseStack] as it was. */
    fun submit(state: BlockEntityRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        if (state.blockEntityType in undrawable) return
        val own = PoseStack().also { it.last().set(poseStack.last()) }
        try {
            Minecraft.getInstance().blockEntityRenderDispatcher.submit(state, own, collector, camera)
        } catch (failure: RuntimeException) {
            undrawable += state.blockEntityType
            LOG.warn("A detached {} cannot be drawn", state.blockEntityType, failure)
        }
    }
}
