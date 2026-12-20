package co.voik.agesandtheart.locomotion.body

import co.voik.agesandtheart.locomotion.InstrumentPanelBlockEntity
import co.voik.agesandtheart.locomotion.LocomotionTags
import co.voik.agesandtheart.locomotion.RailCar
import co.voik.agesandtheart.locomotion.panel.PanelLayout
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.util.ProblemReporter
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.entity.decoration.Cushion
import net.minecraft.world.level.EmptyBlockGetter
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.LiquidBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.levelgen.structure.BoundingBox
import net.minecraft.world.level.storage.TagValueInput
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.util.ArrayDeque

/**
 * A car at a dock squared to the world set down as blocks in it, and found again and taken up as it leaves: everything
 * joined face to face to its connectors within its box, less what the box held besides it as it was set down.
 */
object CarsAsBlocks {
    /** The most blocks a car may be built of. */
    const val MOST_BLOCKS = 2048

    /** Set without telling neighbours, which are told once every block is down. */
    private const val PLACING = Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE or Block.UPDATE_MOVE_BY_PISTON

    /** Taken without dropping anything or emptying what holds things, which goes with the car. */
    private const val TAKING = PLACING or Block.UPDATE_SUPPRESS_DROPS or Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS

    private const val CUSHION_RESTS_ON = 0.01

    /**
     * Sets [body] down as blocks where [squared] puts it, for the car on line [lineId]: what is in its way broken and anything
     * living there pushed out toward [platform], its block entities given what they held and its panels what [panelAt] says,
     * and cushions put on it. Says what its box held besides, to be left where it is as it leaves.
     */
    fun setDown(lineId: Int, body: CarBody, squared: Squared, panelAt: (BlockPos) -> PanelLayout, platform: Direction?, level: ServerLevel): StandingCar {
        val placed = body.blocks.entries.associate { (cell, state) -> squared.worldOf(cell) to squared.inTheWorld(state) }
        val worldBox = squared.worldBoxOf(body.box)
        val heldBesides = blocksIn(worldBox)
            .filter { it !in placed }
            .associateWith(level::getBlockState)
            .filterValues { !it.isAir }
        for (position in placed.keys) if (!level.getBlockState(position).isAir) level.destroyBlock(position, true)
        pushOut(placed, worldBox, platform, level)
        val firstToLast = placed.entries.sortedBy { (_, state) -> isBrittle(state) }
        for ((position, state) in firstToLast) level.setBlock(position, state, PLACING)
        for ((cell, data) in body.blockEntities) {
            val blockEntity = level.getBlockEntity(squared.worldOf(cell)) ?: continue
            blockEntity.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), data))
            blockEntity.setChanged()
        }
        for (panel in body.panels) (level.getBlockEntity(squared.worldOf(panel.cell)) as? InstrumentPanelBlockEntity)?.carry(panelAt(panel.cell))
        fitToNeighbours(firstToLast.map { it.key }, level)
        for (cushion in body.cushions) putDown(cushion, squared, level)
        return StandingCar(lineId, squared, heldBesides)
    }

    /** What looking for a standing car found. */
    sealed interface Finding

    /** Why a car cannot be taken up, and where, if it is one block. */
    data class Refused(val reason: String, val at: BlockPos? = null) : Finding

    /** A car found as it stands, to be taken up: its [body], the blocks it is in the world, its cushions there, and what its panels carry. */
    class Found(val body: CarBody, val blocks: Set<BlockPos>, val cushions: Map<Cushion, BodyCushion>, val panels: Map<BlockPos, PanelLayout>) : Finding

    /** The car [standing], built of [before] as it was set down, found again as it stands now; or why it cannot be taken up. */
    fun find(standing: StandingCar, before: CarBody, level: ServerLevel): Finding {
        val squared = standing.squared
        val worldBox = squared.worldBoxOf(before.box)
        loadAround(worldBox, level)
        fun isOfTheCar(position: BlockPos): Boolean {
            val state = level.getBlockState(position)
            val isSomething = !state.isAir && state.block !is LiquidBlock
            return worldBox.isInside(position) && isSomething && standing.heldBesides[position] != state
        }
        val connectors = blocksIn(worldBox)
            .filter { level.getBlockState(it).block is CarConnectorBlock && isOfTheCar(it) }
        if (connectors.isEmpty()) return Refused("no_connector")
        val joined = joinedTo(connectors, ::isOfTheCar) ?: return Refused("too_many_blocks")
        val unmovable = joined.firstOrNull { position ->
            val state = level.getBlockState(position)
            state.getDestroySpeed(level, position) < 0 || state.`is`(LocomotionTags.DOES_NOT_MOVE)
        }
        if (unmovable != null) return Refused("does_not_move", unmovable)
        val blocks = joined.associate { squared.cellOf(it) to squared.inTheCar(level.getBlockState(it)) }
        val blockEntities = joined.mapNotNull { position ->
            level.getBlockEntity(position)?.let { squared.cellOf(position) to it.saveWithoutMetadata(level.registryAccess()) }
        }.toMap()
        val panels = joined.mapNotNull { position ->
            (level.getBlockEntity(position) as? InstrumentPanelBlockEntity)?.let { squared.cellOf(position) to it.layout }
        }.toMap()
        val cushions = level.getEntitiesOfClass(Cushion::class.java, AABB.of(worldBox))
            .filter { BlockPos.containing(it.position().subtract(0.0, CUSHION_RESTS_ON, 0.0)) in joined }
            .associateWith { BodyCushion(squared.inTheCar(it.position()), squared.inTheCar(Direction.fromYRot(it.yRot.toDouble())), it.color) }
        val body = CarBody(blocks, cushions.values.toList(), blockEntities, before.box)
        if (body.seats.isEmpty()) return Refused("no_seat")
        return Found(body, joined, cushions, panels)
    }

    /**
     * Takes [found] up out of the world, brittle blocks first, and its neighbours told; its cushions with it. Says who sat on
     * each cushion, to be seated in the car.
     */
    fun takeUp(found: Found, level: ServerLevel): Map<ServerPlayer, BodyCushion> {
        val riders = found.cushions.flatMap { (cushion, inTheCar) -> cushion.passengers.filterIsInstance<ServerPlayer>().map { it to inTheCar } }.toMap()
        for (cushion in found.cushions.keys) {
            cushion.ejectPassengers()
            cushion.discard()
        }
        val firstToLast = found.blocks.sortedByDescending { isBrittle(level.getBlockState(it)) }
        for (position in firstToLast) {
            level.removeBlockEntity(position)
            level.setBlock(position, Blocks.AIR.defaultBlockState(), TAKING)
        }
        for (position in firstToLast) {
            Blocks.AIR.defaultBlockState().updateNeighbourShapes(level, position, Block.UPDATE_ALL)
            level.updateNeighborsAt(position, Blocks.AIR)
        }
        return riders
    }

    /** Everything joined face to face to [connectors] that [isOfTheCar], or null where that is more than a car may be. */
    private fun joinedTo(connectors: List<BlockPos>, isOfTheCar: (BlockPos) -> Boolean): Set<BlockPos>? {
        val joined = connectors.toMutableSet()
        val waiting = ArrayDeque(connectors)
        while (waiting.isNotEmpty()) {
            val here = waiting.removeFirst()
            for (side in Direction.entries) {
                val next = here.relative(side)
                if (next in joined || !isOfTheCar(next)) continue
                joined += next
                if (joined.size > MOST_BLOCKS) return null
                waiting += next
            }
        }
        return joined
    }

    /** What hangs on or stands on something else, and so goes down after and comes up before what holds it. */
    private fun isBrittle(state: BlockState): Boolean = !state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)

    /** Each block set down fitted to its new neighbours, and they to it, and told of it. */
    private fun fitToNeighbours(positions: List<BlockPos>, level: ServerLevel) {
        for (position in positions) {
            val state = level.getBlockState(position)
            val fitted = Block.updateFromNeighbourShapes(state, level, position)
            if (fitted != state) level.setBlock(position, fitted, PLACING)
        }
        for (position in positions) {
            val state = level.getBlockState(position)
            state.updateNeighbourShapes(level, position, Block.UPDATE_ALL)
            level.updateNeighborsAt(position, state.block)
        }
    }

    /** Pushes anything living in the way of [placed]'s solid blocks out toward [platform], or up where there is none, as far as it takes. */
    private fun pushOut(placed: Map<BlockPos, BlockState>, worldBox: BoundingBox, platform: Direction?, level: ServerLevel) {
        val solid = placed.filterValues { !it.getCollisionShape(level, BlockPos.ZERO).isEmpty }.keys.map(::AABB)
        fun isInTheWay(box: AABB) = solid.any(box::intersects)
        val pushedToward = platform?.unitVec3 ?: Vec3(0.0, 1.0, 0.0)
        val furthest = maxOf(worldBox.xSpan, worldBox.ySpan, worldBox.zSpan) + 1
        fun mayBePushed(entity: Entity) = entity !is RailCar && entity.vehicle !is RailCar && entity !is Cushion && !entity.isSpectator
        for (entity in level.getEntities(null as Entity?, AABB.of(worldBox), ::mayBePushed)) {
            if (!isInTheWay(entity.boundingBox)) continue
            val clear = (1..furthest).map { pushedToward.scale(it.toDouble()) }.firstOrNull { push ->
                val moved = entity.boundingBox.move(push)
                !isInTheWay(moved) && level.noCollision(entity, moved)
            } ?: continue
            entity.teleportTo(entity.x + clear.x, entity.y + clear.y, entity.z + clear.z)
        }
    }

    private fun putDown(cushion: BodyCushion, squared: Squared, level: ServerLevel) {
        val entity = EntityTypes.CUSHION.create(level, EntitySpawnReason.LOAD) ?: return
        val at = squared.inTheWorld(cushion.at)
        entity.color = cushion.color
        entity.yRot = squared.inTheWorld(cushion.facing).toYRot()
        entity.setPos(at.x, at.y, at.z)
        level.addFreshEntity(entity)
    }

    private fun blocksIn(box: BoundingBox): List<BlockPos> =
        BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ()).map(BlockPos::immutable)

    /** Loads every chunk [worldBox] reaches into, so that a car is found whole. */
    private fun loadAround(worldBox: BoundingBox, level: ServerLevel) {
        for (chunkX in (worldBox.minX() shr 4)..(worldBox.maxX() shr 4)) for (chunkZ in (worldBox.minZ() shr 4)..(worldBox.maxZ() shr 4)) level.getChunk(chunkX, chunkZ)
    }
}
