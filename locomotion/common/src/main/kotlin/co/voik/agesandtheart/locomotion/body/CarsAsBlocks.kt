package co.voik.agesandtheart.locomotion.body

import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import co.voik.agesandtheart.locomotion.RailSupportBlock
import co.voik.agesandtheart.locomotion.InstrumentPanelBlockEntity
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.TrackAnchorBlock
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
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.material.FluidState
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.item.ItemStack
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
 * A car at rest square to the world set down as blocks in it, and taken up as it leaves: what stands in its cells then,
 * and what hangs on them. A car to be made is found by what is joined to its bogeys.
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
     * and cushions put on it. A block whose cell is an anchor's is carried by the anchor, with what it held.
     */
    fun setDown(lineId: Int, body: CarBody, squared: Squared, panelAt: (BlockPos) -> PanelLayout, platform: Direction?, level: ServerLevel): StandingCar {
        val placed = body.blocks.entries.associate { (cell, state) -> squared.worldOf(cell) to squared.inTheWorld(state) }
        val heldData = JoinedBlockEntities.inTheWorld(body.blockEntities, squared)
        val worldBox = squared.worldBoxOf(body.box)
        val onAnchors = placed.keys.filter { TrackAnchorBlock.holdsTrack(level.getBlockState(it)) }.toSet()
        for (position in placed.keys - onAnchors) if (!level.getBlockState(position).isAir) level.destroyBlock(position, true)
        pushOut(placed, worldBox, platform, level)
        for (position in onAnchors) {
            CarriedBlocks.letGo(level, position)?.let { (held, data) -> CarriedBlocks.drop(held, data, position, level, by = null) }
            CarriedBlocks.carry(level, position, placed.getValue(position), heldData[squared.cellOf(position)])
        }
        val firstToLast = placed.entries.filter { it.key !in onAnchors }.sortedBy { (_, state) -> isBrittle(state) }
        for ((position, state) in firstToLast) level.setBlock(position, state, PLACING)
        for ((cell, data) in heldData) {
            if (squared.worldOf(cell) in onAnchors) continue
            val blockEntity = level.getBlockEntity(squared.worldOf(cell)) ?: continue
            blockEntity.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), data))
            blockEntity.setChanged()
        }
        for (panel in body.panels) (level.getBlockEntity(squared.worldOf(panel.cell)) as? InstrumentPanelBlockEntity)?.carry(panelAt(panel.cell))
        fitToNeighbours(firstToLast.map { it.key }, level)
        for (cushion in body.cushions) putDown(cushion, squared, level)
        return StandingCar(lineId, squared)
    }

    /** Whether any block of [body], standing as [squared] puts it, would stand where a rail support does. */
    fun overlapsASupport(body: CarBody, squared: Squared, level: BlockGetter): Boolean =
        body.blocks.keys.any { level.getBlockState(squared.worldOf(it)).block is RailSupportBlock }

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

    /**
     * A car found as it stands, to be taken up: its [body], the blocks it is in the world, its cushions there, and what its
     * panels carry. Its doors to be shut once it is under way are shut in its body, and are in [stillOpen] as they stand.
     */
    class Found(
        val body: CarBody,
        val blocks: Set<BlockPos>,
        val cushions: Map<Cushion, BodyCushion>,
        val panels: Map<BlockPos, PanelLayout>,
        val stillOpen: Map<BlockPos, BlockState> = emptyMap(),
    ) : Finding

    /** The car [standing], built of [before] as it was set down, as it stands now to be taken up; or why it cannot be. */
    fun find(standing: StandingCar, before: CarBody, level: ServerLevel): Finding {
        val squared = standing.squared
        loadAround(squared.worldBoxOf(before.box.inflatedBy(1)), level)
        val cells = before.blocks.keys.map(squared::worldOf).filter { isACarsBlock(it, level) }.toSet()
        val withWhatHangs = cells + whatHangsOn(cells, level)
        if (withWhatHangs.none { BogeyBlock.mountingOf(CarriedBlocks.stateAt(level, it)) != null }) return Refused("no_bogey")
        return foundOf(squared, withWhatHangs, level)
    }

    /** All that is still there of the car [standing], built of [before] as it was set down, but what cannot be moved, to be taken apart. */
    fun whatIsLeftOf(standing: StandingCar, before: CarBody, level: ServerLevel): Found? {
        val squared = standing.squared
        loadAround(squared.worldBoxOf(before.box.inflatedBy(1)), level)
        fun mayMoveAt(position: BlockPos) = mayMove(CarriedBlocks.stateAt(level, position), position, level)
        val cells = before.blocks.keys.map(squared::worldOf).filter { isACarsBlock(it, level) && mayMoveAt(it) }.toSet()
        val withWhatHangs = cells + whatHangsOn(cells, level).filter(::mayMoveAt)
        return foundOf(squared, if (withWhatHangs.size <= MOST_BLOCKS) withWhatHangs else cells, level) as? Found
    }

    /** What finding a car to make it found: the blocks it would be, what is wrong with it, and the car, where nothing is. */
    class Detected(val blocks: Set<BlockPos>, val problems: List<Refused>, val found: Found?)

    /**
     * The car standing square as [squared] puts it: everything joined face to face to every bogey within [reach] that
     * [isOnItsLine], other bogeys among it, that is not [scenery] standing unchanged, and every block in [ownCells], the cells of a car made there already; never a
     * block of [otherCars], the cells of other cars standing as blocks, nor one that [isAnotherLines]. A bogey joins nothing
     * the way its track lies, the ground under a car standing on its track and the roof over one hung from it, though a
     * block there may join the car another way. A stop plate goes with what it lies on.
     */
    fun detect(
        squared: Squared,
        reach: BoundingBox,
        scenery: Map<BlockPos, BlockState>,
        ownCells: Set<BlockPos>,
        otherCars: Set<BlockPos>,
        level: ServerLevel,
        isAnotherLines: (BlockPos) -> Boolean = { false },
        isOnItsLine: (BlockPos) -> Boolean = { true },
    ): Detected {
        loadAround(reach, level)
        fun isOfTheCar(position: BlockPos): Boolean {
            val state = CarriedBlocks.carsStateAt(level, position) ?: return false
            val isCarried = CarriedBlocks.isCarriedAt(level, position)
            val isNotScenery = position in ownCells || isCarried || scenery[position] != state
            val isAnotherCars = position in otherCars || isAnotherLines(position)
            val liesOnWhatIsNotTheCars = state.block is StopPlateBlock && position !in ownCells && !isCarried && !isOfTheCar(position.below())
            return isSomething(state) && isNotScenery && !isAnotherCars && !liesOnWhatIsNotTheCars
        }
        val bogeys = blocksIn(reach).filter { BogeyBlock.mountingOf(CarriedBlocks.stateAt(level, it)) != null && isOnItsLine(it) && isOfTheCar(it) }
        if (bogeys.isEmpty()) return Detected(emptySet(), listOf(Refused("no_bogey")), null)
        val joined = mutableSetOf<BlockPos>()
        val problems = mutableListOf<Refused>()
        for (bogey in bogeys) {
            if (bogey in joined) continue
            if (joined.isNotEmpty()) problems += Refused("separate_pieces", bogey)
            joinTo(bogey, joined, ::isOfTheCar) { from, side -> isTowardItsTrack(from, side, level) }
            if (joined.size > MOST_BLOCKS) break
        }
        if (joined.size > MOST_BLOCKS) problems += Refused("too_many_blocks")
        problems += joined.filter { !mayMove(CarriedBlocks.stateAt(level, it), it, level) }.map { Refused("does_not_move", it) }
        if (problems.isNotEmpty()) return Detected(joined, problems, null)
        return when (val finding = foundOf(squared, joined, level)) {
            is Found -> Detected(joined, emptyList(), finding)
            is Refused -> Detected(joined, listOf(finding), null)
        }
    }

    /** The car that [positions] are, standing square as [squared] puts it, with what it carries; or why it cannot move. */
    private fun foundOf(squared: Squared, positions: Set<BlockPos>, level: ServerLevel): Finding {
        val unmovable = positions.firstOrNull { !mayMove(CarriedBlocks.stateAt(level, it), it, level) }
        if (unmovable != null) return Refused("does_not_move", unmovable)
        if (positions.size > MOST_BLOCKS) return Refused("too_many_blocks")
        val blocks = StopPlateBlock.joinedWithin(positions.associate { squared.cellOf(it) to squared.inTheCar(CarriedBlocks.stateAt(level, it)) })
        val savedInTheWorld = positions.mapNotNull { position -> CarriedBlocks.dataAt(level, position)?.let { position to it } }.toMap()
        val blockEntities = JoinedBlockEntities.inTheCar(savedInTheWorld, squared).mapKeys { (position, _) -> squared.cellOf(position) }
        val panels = positions.mapNotNull { position ->
            (level.getBlockEntity(position) as? InstrumentPanelBlockEntity)?.let { squared.cellOf(position) to it.layout }
        }.toMap()
        val cushions = cushionsOn(positions, level)
            .associateWith { BodyCushion(squared.inTheCar(it.position()), squared.inTheCar(Direction.fromYRot(it.yRot.toDouble())), it.color) }
        return Found(CarBody(blocks, cushions.values.toList(), blockEntities), positions, cushions, panels)
    }

    /** The cushions in [level] resting on the blocks at [positions]. */
    fun cushionsOn(positions: Set<BlockPos>, level: Level): List<Cushion> {
        val reach = BoundingBox.encapsulatingPositions(positions).orElse(null) ?: return emptyList()
        return level.getEntitiesOfClass(Cushion::class.java, AABB.of(reach).inflate(1.0))
            .filter { BlockPos.containing(it.position().subtract(0.0, CUSHION_RESTS_ON, 0.0)) in positions }
    }

    /** Whether [state] may be a car's: not air or liquid, nor a rail support, which is the track's. */
    private fun isSomething(state: BlockState): Boolean = !state.isAir && state.block !is LiquidBlock && state.block !is RailSupportBlock

    /** Whether there is a block at [position] that may be a car's: one an anchor carries, or any but an anchor. */
    private fun isACarsBlock(position: BlockPos, level: ServerLevel): Boolean = CarriedBlocks.carsStateAt(level, position)?.let(::isSomething) == true

    private fun mayMove(state: BlockState, position: BlockPos, level: ServerLevel): Boolean =
        state.getDestroySpeed(level, position) >= 0 && !state.`is`(LocomotionTags.DOES_NOT_MOVE)

    /**
     * What hangs on [blocks] and would not stand without them, as each block's own `canSurvive` says with them taken away:
     * a torch on a wall of them, a carpet on a floor, and so on outward, a lantern on a chain on them.
     */
    private fun whatHangsOn(blocks: Set<BlockPos>, level: ServerLevel): Set<BlockPos> {
        val hanging = mutableSetOf<BlockPos>()
        var taken = blocks
        while (true) {
            val view = WithoutBlocks(level, taken)
            val next = taken.flatMap { position -> Direction.entries.map(position::relative) }.toSet()
                .filter { it !in taken }
                .filter { position ->
                    val state = level.getBlockState(position)
                    isSomething(state) && !state.canSurvive(view, position)
                }
            if (next.isEmpty() || taken.size > MOST_BLOCKS) return hanging
            hanging += next
            taken = taken + next
        }
    }

    /** [level] with [taken] empty, for asking what would stand without them. */
    private class WithoutBlocks(private val level: LevelReader, private val taken: Set<BlockPos>) : LevelReader by level {
        override fun getBlockState(pos: BlockPos): BlockState = if (pos in taken) Blocks.AIR.defaultBlockState() else level.getBlockState(pos)

        override fun getFluidState(pos: BlockPos): FluidState = if (pos in taken) Fluids.EMPTY.defaultFluidState() else level.getFluidState(pos)

        override fun getBlockEntity(pos: BlockPos): BlockEntity? = if (pos in taken) null else level.getBlockEntity(pos)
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
        val carried = found.blocks.filter { CarriedBlocks.isCarriedAt(level, it) }.toSet()
        for (position in carried) CarriedBlocks.letGo(level, position)
        val firstToLast = (found.blocks - carried).sortedByDescending { isBrittle(level.getBlockState(it)) }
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

    /** Everything joined face to face to [start] that [isOfTheCar], added to [joined], until it holds more than a car may be. */
    private fun joinTo(
        start: BlockPos,
        joined: MutableSet<BlockPos>,
        isOfTheCar: (BlockPos) -> Boolean,
        isNotJoinedThatWay: (BlockPos, Direction) -> Boolean,
    ) {
        joined += start
        val waiting = ArrayDeque(listOf(start))
        while (waiting.isNotEmpty()) {
            val here = waiting.removeFirst()
            for (side in Direction.entries) {
                val next = here.relative(side)
                if (next in joined || isNotJoinedThatWay(here, side) || !isOfTheCar(next)) continue
                joined += next
                if (joined.size > MOST_BLOCKS) return
                waiting += next
            }
        }
    }

    /** Whether [side] of [position] is the way the track lies from a bogey there. */
    private fun isTowardItsTrack(position: BlockPos, side: Direction, level: ServerLevel): Boolean {
        val state = CarriedBlocks.stateAt(level, position)
        return state.block is BogeyBlock && state.getValue(BogeyBlock.RAIL) == side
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
            val blockEntity = data?.let { CarriedBlocks.blockEntityOf(state, it, position, level.registryAccess()) }
            val drops = Block.getDrops(state, level, position, blockEntity)
            drops.forEach { Block.popResource(level, position, it) }
            state.spawnAfterBreak(level, position, ItemStack.EMPTY, true)
            CarriedBlocks.spillHeld(blockEntity, data, drops, position, level)
        }
        for (cushion in body.cushions) drop(cushion, BlockPos.containing(pose.placeFromFloor(cushion.at.subtract(body.floorMiddle))), level)
    }

    /** [cushion] dropped at [position] as an item. */
    fun drop(cushion: BodyCushion, position: BlockPos, level: ServerLevel) {
        val dropped = EntityTypes.CUSHION.create(level, EntitySpawnReason.LOAD) ?: return
        dropped.color = cushion.color
        Block.popResource(level, position, dropped.pickResult)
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
