package co.voik.agesandtheart.locomotion.body

import co.voik.agesandtheart.locomotion.InstrumentPanelBlockEntity
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.LocomotionTags
import co.voik.agesandtheart.locomotion.RailCar
import co.voik.agesandtheart.locomotion.panel.PanelLayout
import co.voik.agesandtheart.locomotion.track.Gauge
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.util.ProblemReporter
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.entity.decoration.Cushion
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.EmptyBlockGetter
import net.minecraft.world.Container
import net.minecraft.world.Containers
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntity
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
 * joined face to face to its bogeys on track within its box, less what the box held besides it as it was set down.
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
        val heldBesides = heldBesides(worldBox, placed.keys, level)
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

    /** Why a car cannot be taken up, and where, if it is one block, or which gauge of track, if it wants a bogey for one. */
    data class Refused(val reason: String, val at: BlockPos? = null, val gauge: Gauge? = null) : Finding {
        /** What its message says it about: where, or which gauge. */
        val about: Array<Any> get() = when {
            at != null -> arrayOf(at.x, at.y, at.z)
            gauge != null -> arrayOf(Component.translatable("gauge.${Locomotion.MOD_ID}.${gauge.serializedName}"))
            else -> emptyArray()
        }
    }

    /** A car found as it stands, to be taken up: its [body], the blocks it is in the world, its cushions there, and what its panels carry. */
    class Found(val body: CarBody, val blocks: Set<BlockPos>, val cushions: Map<Cushion, BodyCushion>, val panels: Map<BlockPos, PanelLayout>) : Finding

    /** The car [standing], built of [before] as it was set down, found again as it stands now; or why it cannot be taken up. */
    fun find(standing: StandingCar, before: CarBody, level: ServerLevel): Finding = find(standing.squared, before.box, standing.heldBesides, level)

    /**
     * The car standing square as [squared] puts it, within the cells [box]: everything joined face to face to its bogeys on track
     * there, less what [heldBesides] says stood there and still stands unchanged; or why there is no car there to take.
     */
    fun find(squared: Squared, box: BoundingBox, heldBesides: Map<BlockPos, BlockState>, level: ServerLevel): Finding {
        val worldBox = squared.worldBoxOf(box)
        loadAround(worldBox, level)
        fun isOfTheCar(position: BlockPos): Boolean {
            val state = level.getBlockState(position)
            val isSomething = !state.isAir && state.block !is LiquidBlock
            return worldBox.isInside(position) && isSomething && heldBesides[position] != state
        }
        val bogeys = blocksIn(worldBox)
            .filter { BogeyBlock.mountingOf(level.getBlockState(it)) != null && isOfTheCar(it) }
        if (bogeys.isEmpty()) return Refused("no_bogey")
        val joined = joinedTo(bogeys, ::isOfTheCar) ?: return Refused("too_many_blocks")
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
        return Found(CarBody(blocks, cushions.values.toList(), blockEntities, box), joined, cushions, panels)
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

    /** What [worldBox] holds now that is not air, besides the blocks of [car]. */
    fun heldBesides(worldBox: BoundingBox, car: Set<BlockPos>, level: ServerLevel): Map<BlockPos, BlockState> =
        blocksIn(worldBox).filter { it !in car }.associateWith(level::getBlockState).filterValues { !it.isAir }

    /** Everything joined face to face to [bogeys] that [isOfTheCar], or null where that is more than a car may be. */
    private fun joinedTo(bogeys: List<BlockPos>, isOfTheCar: (BlockPos) -> Boolean): Set<BlockPos>? {
        val joined = bogeys.toMutableSet()
        val waiting = ArrayDeque(bogeys)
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

    /**
     * Lifts whatever is a little sunk into [placed]'s solid blocks onto them, and pushes anything else in their way, but a
     * player, out toward [platform], or up where there is none, as far as it takes. A player is where their own client has
     * them, standing in the car, and the server only hears of it a moment late.
     */
    private fun pushOut(placed: Map<BlockPos, BlockState>, worldBox: BoundingBox, platform: Direction?, level: ServerLevel) {
        val solid = placed.flatMap { (position, state) -> state.getCollisionShape(level, position).toAabbs().map { it.move(position) } }
        fun isInTheWay(box: AABB) = solid.any(box::intersects)
        val pushedToward = platform?.unitVec3 ?: Vec3(0.0, 1.0, 0.0)
        val furthest = maxOf(worldBox.xSpan, worldBox.ySpan, worldBox.zSpan) + 1
        fun mayBeMoved(entity: Entity) = entity !is RailCar && entity.vehicle !is RailCar && entity !is Cushion && !entity.isSpectator
        fun liftedOnto(entity: Entity): Vec3? {
            val top = solid.filter(entity.boundingBox::intersects).maxOfOrNull { it.maxY } ?: return null
            return Vec3(0.0, top - entity.y, 0.0).takeIf { it.y in 0.0..LIFTED_AT_MOST }
        }
        for (entity in level.getEntities(null as Entity?, AABB.of(worldBox), ::mayBeMoved)) {
            if (!isInTheWay(entity.boundingBox)) continue
            val pushedOut = if (entity is Player) emptyList() else (1..furthest).map { pushedToward.scale(it.toDouble()) }
            val moves = listOfNotNull(liftedOnto(entity)) + pushedOut
            val clear = moves.firstOrNull { move ->
                val moved = entity.boundingBox.move(move)
                !isInTheWay(moved) && level.noCollision(entity, moved)
            } ?: continue
            entity.teleportTo(entity.x + clear.x, entity.y + clear.y, entity.z + clear.z)
        }
    }

    /**
     * [body], hung as [pose], broken down where it is: each block dropped as if broken there, what a block held dropped with
     * it, and each cushion dropped as one.
     */
    fun breakDown(body: CarBody, pose: CarPose, level: ServerLevel) {
        fun worldOf(cell: BlockPos): BlockPos = BlockPos.containing(pose.placeFromFloor(body.fromFloor(cell).add(HALF, HALF, HALF)))
        for ((cell, state) in body.blocks) {
            val position = worldOf(cell)
            val data = body.blockEntities[cell]
            val blockEntity = data?.let { BlockEntity.loadStatic(position, state, it, level.registryAccess()) }
            if (blockEntity is Container) Containers.dropContents(level, position, blockEntity)
            Block.dropResources(state, level, position, blockEntity)
        }
        for (cushion in body.cushions) {
            val dropped = EntityTypes.CUSHION.create(level, EntitySpawnReason.LOAD) ?: continue
            dropped.color = cushion.color
            Block.popResource(level, BlockPos.containing(pose.placeFromFloor(cushion.at.subtract(body.floorMiddle))), dropped.pickResult)
        }
    }

    private const val HALF = 0.5

    /** The most whoever stands a little sunk into a car set down is lifted onto it, rather than pushed out of it. */
    private const val LIFTED_AT_MOST = 0.5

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
