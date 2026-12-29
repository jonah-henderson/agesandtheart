package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.BogeyBlock
import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.Squared
import co.voik.agesandtheart.locomotion.ride.CarState
import co.voik.agesandtheart.locomotion.ride.Lock
import co.voik.agesandtheart.locomotion.ride.LockAlong
import co.voik.agesandtheart.locomotion.ride.Pace
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Mounting
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import com.mojang.serialization.JsonOps
import io.kotest.core.spec.style.FunSpec
import net.minecraft.SharedConstants
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.MappedRegistry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.server.Bootstrap
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.EmptyBlockGetter
import net.minecraft.world.level.LevelHeightAccessor
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.block.state.BlockState
import java.util.IdentityHashMap
import kotlin.math.abs

/**
 * A car on a single bogey turning to take the track beyond a transfer, as `notes/rail-cars.md` rules: a lift standing on level
 * track, its other bogey on its back, coming to a shaft ahead of it.
 */
class TurningAcrossCheck : FunSpec({
    SharedConstants.tryDetectVersion()
    Bootstrap.bootStrap()
    val gauge = Gauge.STANDARD
    val start = BlockPos(0, 80, 0)
    val atTheShaft = BlockPos(0, 80, 8)
    val shaftFoot = BlockPos(0, 82, 10)
    val shaftTop = BlockPos(0, 94, 10)
    fun TrackNetwork.done(result: TrackNetwork.Result<TrackNetwork, *>) = (result as? TrackNetwork.Result.Done)?.value ?: error("refused: $result")
    val network = TrackNetwork(setOf(start, atTheShaft, shaftFoot, shaftTop), emptyList())
        .let { it.withLink(start, atTheShaft, gauge, holdsLaidTrack = false).first }
        .let { it.withLink(shaftFoot, shaftTop, gauge, holdsLaidTrack = false).first }
        .let { it.done(it.transferred(atTheShaft, shaftFoot)) }

    val under = Mounting(gauge, Direction.DOWN)
    val behind = Mounting(gauge, Direction.SOUTH)
    val bogeyBlock = unregisteredBogey(gauge)
    fun bogey(mounting: Mounting) = bogeyBlock.mountedState(mounting.rail, mounting.trackAxis)
    val platform = (-1..1).flatMap { x -> (-1..1).map { z -> BlockPos(x, 1, z) } }.associateWith { Blocks.OAK_PLANKS.defaultBlockState() }
    val lift = CarBody(platform + mapOf(BlockPos(0, 0, 0) to bogey(under), BlockPos(0, 2, 2) to bogey(behind)))

    val chain = checkNotNull(network.chainThrough(start)?.startingAt(start))
    val track = network.trackOf(chain)
    fun standingBelow(body: CarBody) = RailLine(
        id = 1,
        legs = listOf(Leg(chain.anchors, track, under)),
        pace = Pace.SMOOTH,
        car = CarState(facesOnward = true, standingAt = 3.0),
        body = LineBody(0, body.holdings, emptyList()),
    )

    test("a lift turns its back to a shaft ahead of it, slides nowhere, and comes back the way it went") {
        val going = checkNotNull(LineRoutes.to(standingBelow(lift), shaftTop, network, lift, 3.0)) { "it found no way up the shaft" }
        check(going.legs.map { it.mounting } == listOf(under, behind))
        val saved = Leg.CODEC.encodeStart(JsonOps.INSTANCE, going.legs[1]).getOrThrow()
        check(Leg.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().turn == going.legs[1].turn) { "its turn is not saved" }

        val atTheEnd = going.copy(car = CarState(facesOnward = true, standingAt = track.length))
        val before = atTheEnd.poseAt(0.0)
        val crossing = Crossing(toLeg = 1, departed = 0)
        val up = atTheEnd.arrivedAcross(crossing)
        val after = up.poseAt(0.0)
        check(before.facing.z > 0.99 && after.facing.z < -0.99) { "it faced ${before.facing}, then ${after.facing}" }
        check(before.placeFromFloor().distanceTo(after.placeFromFloor()) < 0.01) { "it slid from ${before.placeFromFloor()} to ${after.placeFromFloor()}" }
        check(atTheEnd.ticksToCross(crossing, 0.0) >= CarState.TURN_TICKS) { "it turned too fast" }

        val locked = atTheEnd.copy(lockAlong = LockAlong(Lock.upright(before, facesOnward = true))).arrivedAcross(crossing).poseAt(0.0)
        check(locked.facing.z < -0.99) { "locked, it kept facing ${locked.facing}" }

        val back = checkNotNull(LineRoutes.to(up, start, network, lift, 0.0)) { "it found no way back" }
        val below = back.arrivedAcross(Crossing(toLeg = 1, departed = 0)).poseAt(0.0)
        check(below.placeFromFloor().distanceTo(before.placeFromFloor()) < 0.01) { "it came back to ${below.placeFromFloor()}" }
    }

    test("a lift with one bogey under it and two on its back turns on the one, there and back; with two under it, it does not") {
        val twoBehind = CarBody(platform + mapOf(BlockPos(0, 0, 0) to bogey(under), BlockPos(0, 1, 2) to bogey(behind), BlockPos(0, 3, 2) to bogey(behind)))
        val up = checkNotNull(LineRoutes.to(standingBelow(twoBehind), shaftTop, network, twoBehind, 3.0)) { "it did not turn on the bogey under it" }
        val onTheShaft = up.copy(car = CarState(facesOnward = true, standingAt = track.length)).arrivedAcross(Crossing(toLeg = 1, departed = 0))
        val back = checkNotNull(LineRoutes.to(onTheShaft, start, network, twoBehind, 0.0)) { "it found no way back" }
        val crossing = Crossing(toLeg = 1, departed = 0)
        val halfway = back.poseAt(0.0).placeFromFloor()
        val slid = back.copy(crossing = crossing).poseAt(RailLine.CROSSING_PAUSE + 20.0)
        check(slid.facing.z < -0.99 && slid.placeFromFloor().distanceTo(halfway) < 0.01) { "it turned before it was back on the bogey under it: ${slid.facing}" }
        check(back.arrivedAcross(crossing).poseAt(0.0).placeFromFloor().distanceTo(halfway) < 0.01)

        val twoUnder = CarBody(platform + mapOf(BlockPos(0, 0, -1) to bogey(under), BlockPos(0, 0, 1) to bogey(under), BlockPos(0, 2, 2) to bogey(behind)))
        check(LineRoutes.to(standingBelow(twoUnder), shaftTop, network, twoUnder, 3.0) == null)
    }

    test("wherever a car stops on level track or up a shaft there is a place within a block it stands square, and none on a slope") {
        val world = LevelHeightAccessor.create(WORLD_FROM, WORLD_HEIGHT)
        fun nearestSquare(line: RailLine, near: Double) = RestingPlaces.squareNear(line, lift, near, world).firstOrNull()
        fun checkSquareAllAlong(line: RailLine) {
            for (tenth in 20..60) {
                val near = tenth / 10.0
                val square = checkNotNull(nearestSquare(line, near)) { "nowhere square near $near on ${line.mounting}" }
                val pose = line.copy(car = line.car.copy(standingAt = square)).poseAt(0.0)
                check(Squared.of(pose, lift) != null && abs(square - near) <= 0.5 + 1.0e-6) { "$square is not square near $near" }
            }
        }
        val level = standingBelow(lift)
        checkSquareAllAlong(level)
        checkSquareAllAlong(level.copy(car = level.car.copy(facesOnward = false)))
        val going = checkNotNull(LineRoutes.to(level, shaftTop, network, lift, 3.0))
        checkSquareAllAlong(going.copy(car = CarState(standingAt = track.length)).arrivedAcross(Crossing(toLeg = 1, departed = 0)))

        val slopeTop = BlockPos(0, 88, 16)
        val slope = TrackNetwork(setOf(start, slopeTop), emptyList()).withLink(start, slopeTop, gauge, holdsLaidTrack = false).first
        val slopeChain = checkNotNull(slope.chainThrough(start)?.startingAt(start))
        val climbing = level.copy(legs = listOf(Leg(slopeChain.anchors, slope.trackOf(slopeChain), under)))
        check(nearestSquare(climbing, climbing.track.length / 2) == null) { "it would stand square on a slope" }
    }

    test("a dock's car is on the side its nearest bogey holds it on, wherever along the track that is") {
        val along = network.pointOf(start).let { BlockPos.containing(it.add(0.0, 0.0, 3.0)) }
        fun planWith(rail: Direction) = checkNotNull(
            DockPlans.of(start, network, blocksOf(mapOf(along to bogeyBlock.mountedState(rail, Direction.Axis.Z, null))), bogeyFor = { bogeyBlock }),
        )
        for (rail in listOf(Direction.UP, Direction.DOWN)) {
            val plan = planWith(rail)
            check(plan.side == rail.opposite && plan.dockLeg.isPlaced && plan.dockLeg.bogeys.keys == setOf(along)) { "on ${plan.side}, by ${plan.dockLeg.bogeys}" }
        }
    }

    test("a dock shows a bogey wanted on each side of the car, past a junction too, and one put on any takes it up without moving it") {
        val junction = BlockPos(0, 80, 4)
        val withASiding = TrackNetwork(network.anchors + junction + BlockPos(6, 80, 12), emptyList())
            .let { it.withLink(start, junction, gauge, holdsLaidTrack = false).first }
            .let { it.withLink(junction, atTheShaft, gauge, holdsLaidTrack = false).first }
            .let { it.withLink(junction, BlockPos(6, 80, 12), gauge, holdsLaidTrack = false).first }
            .let { it.withLink(shaftFoot, shaftTop, gauge, holdsLaidTrack = false).first }
            .let { it.done(it.transferred(atTheShaft, shaftFoot)) }
        fun planWith(bogeys: Map<BlockPos, BlockState>, detected: Set<BlockPos> = platform.keys + BlockPos(0, 0, 0), on: TrackNetwork = network): DockPlan {
            fun plan(blocks: Map<BlockPos, BlockState>, cells: Set<BlockPos>) =
                checkNotNull(DockPlans.of(start, on, blocksOf(blocks), onSide = Direction.UP, carCells = cells, bogeyFor = { bogeyBlock }))
            val squared = plan(emptyMap(), emptySet()).squared
            val blocks = (platform + bogeys).entries.associate { (cell, state) -> squared.worldOf(cell) to squared.inTheWorld(state) }
            return plan(blocks, detected.map(squared::worldOf).toSet())
        }
        val onItsBogeyAlone = mapOf(BlockPos(0, 0, 0) to bogey(under))
        val plan = planWith(onItsBogeyAlone)
        check(plan.ghosts.map { it.rail }.toSet() == Direction.Plane.HORIZONTAL.toSet()) { "ghosts only on ${plan.ghosts.map { it.rail }}" }
        for (ghost in plan.ghosts) {
            val added = ghost.bogeys.keys.associate { plan.squared.cellOf(it) to bogey(ghost.mounting) }
            val fitted = CarBody(platform + onItsBogeyAlone + added)
            val going = checkNotNull(LineRoutes.to(standingBelow(fitted), shaftTop, network, fitted, 3.0)) { "one on its ${ghost.rail} would not take it up" }
            val atTheEnd = going.copy(car = CarState(facesOnward = true, standingAt = track.length))
            val moved = atTheEnd.arrivedAcross(Crossing(toLeg = 1, departed = 0)).poseAt(0.0).placeFromFloor().distanceTo(atTheEnd.poseAt(0.0).placeFromFloor())
            check(moved < 1) { "one on its ${ghost.rail} moved it $moved" }
            check(planWith(onItsBogeyAlone + added).ghosts.isEmpty()) { "with one on its ${ghost.rail} it still wants more" }
        }
        check(planWith(onItsBogeyAlone, detected = emptySet()).ghosts.map { it.bogeys }.toSet() == plan.ghosts.map { it.bogeys }.toSet()) { "they move once it is detected" }
        check(withASiding.legsThrough(start)?.chains?.size == 1) { "the siding makes no junction before the shaft" }
        check(planWith(onItsBogeyAlone, on = withASiding).ghosts.size == 4) { "none past a junction" }
        val onTwo = planWith(mapOf(BlockPos(0, 0, -1) to bogey(under), BlockPos(0, 0, 1) to bogey(under)), detected = emptySet()).ghosts
        check(onTwo.map { it.rail } == listOf(Direction.NORTH)) { "a car on two bogeys was shown ${onTwo.map { it.rail }}" }
    }
})

private const val WORLD_FROM = -64
private const val WORLD_HEIGHT = 384

/** A bogey of [gauge] in no registry: a block may be made only while its registry is open, as it is not once the game has begun. */
internal fun unregisteredBogey(gauge: Gauge): BogeyBlock = unregistered("bogey_for_a_check") { BogeyBlock(gauge, it) }

/** A block [made] of its properties, named [name], outside the registry. */
internal fun <B : Block> unregistered(name: String, made: (BlockBehaviour.Properties) -> B): B {
    fun open(field: String, value: Any) = MappedRegistry::class.java.getDeclaredField(field).apply { isAccessible = true }.set(BuiltInRegistries.BLOCK, value)
    open("frozen", false)
    open("unregisteredIntrusiveHolders", IdentityHashMap<Any, Any>())
    val key = ResourceKey.create(Registries.BLOCK, Locomotion.id(name))
    return made(BlockBehaviour.Properties.of().setId(key)).also { open("frozen", true) }
}

/** A level of [blocks] and nothing else. */
internal fun blocksOf(blocks: Map<BlockPos, BlockState>) = object : BlockGetter by EmptyBlockGetter.INSTANCE {
    override fun getBlockState(pos: BlockPos): BlockState = blocks[pos] ?: Blocks.AIR.defaultBlockState()
}
