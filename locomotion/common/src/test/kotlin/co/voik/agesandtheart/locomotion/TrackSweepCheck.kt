package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.ride.CarRoom
import co.voik.agesandtheart.locomotion.ride.CarState
import co.voik.agesandtheart.locomotion.ride.Pace
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Mounting
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import io.kotest.core.spec.style.FunSpec
import net.minecraft.SharedConstants
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.Bootstrap
import net.minecraft.world.level.block.Blocks

/** What is in a car's way is found along every branch it can take, ahead and behind, and nothing beside it is. */
class TrackSweepCheck : FunSpec({
    SharedConstants.tryDetectVersion()
    Bootstrap.bootStrap()

    val gauge = Gauge.STANDARD
    val start = BlockPos(0, 80, 0)
    val switch = BlockPos(0, 80, 20)
    val straightEnd = BlockPos(0, 80, 60)
    val branchEnd = BlockPos(20, 80, 50)
    val network = TrackNetwork(setOf(start, switch, straightEnd, branchEnd), emptyList())
        .withLink(start, switch, gauge, holdsLaidTrack = false).first
        .withLink(switch, straightEnd, gauge, holdsLaidTrack = false).first
        .withLink(switch, branchEnd, gauge, holdsLaidTrack = false).first
    val mounting = Mounting(gauge, Direction.DOWN)
    val chain = checkNotNull(network.chainThrough(start)?.startingAt(start))

    /** A car with a post on its right side only, as it faces. */
    val post = BlockPos(2, 2, 0)
    val floor = (-1..1).flatMap { x -> (-1..1).map { z -> BlockPos(x, 1, z) } }.associateWith { Blocks.OAK_PLANKS.defaultBlockState() }
    val bogey = unregisteredBogey(gauge).mountedState(mounting.rail, mounting.trackAxis)
    val body = CarBody(floor + mapOf(BlockPos(0, 0, 0) to bogey, post to Blocks.STONE.defaultBlockState()))
    fun lineFacing(onward: Boolean) = RailLine(
        id = 1,
        legs = listOf(Leg(chain.anchors, network.trackOf(chain), mounting)),
        pace = Pace.SMOOTH,
        car = CarState(facesOnward = onward, standingAt = 10.0),
        body = LineBody(0, body.holdings, emptyList()),
    )

    fun foundOf(blocks: Set<BlockPos>, facesOnward: Boolean): Set<BlockPos> {
        val probe = CarRoom.BlockProbe(blocksOf(blocks.associateWith { Blocks.STONE.defaultBlockState() })) { true }
        return TrackSweep.poses(lineFacing(facesOnward), body, network, 0.0).flatMapTo(HashSet()) { CarRoom.blocksInTheWay(body, it, probe) }
    }

    test("a block on each branch past a switch and one behind the car are found, and one far beside the track is not") {
        val onTheStraight = BlockPos(0, 81, 45)
        val branch = network.trackOf(checkNotNull(network.chainThrough(branchEnd)?.startingAt(branchEnd)))
        val onTheBranch = BlockPos.containing(branch.pointAt(8.0)).above()
        val behind = BlockPos(0, 81, 4)
        val besideIt = BlockPos(-12, 81, 30)
        val found = foundOf(setOf(onTheStraight, onTheBranch, behind, besideIt), facesOnward = true)
        check(found == setOf(onTheStraight, onTheBranch, behind)) { "it found $found" }
    }

    test("a car wider on one side is in the way on the side it faces that way, and on the other turned round") {
        val sides = setOf(BlockPos(-2, 82, 45), BlockPos(2, 82, 45))
        val onward = foundOf(sides, facesOnward = true)
        val back = foundOf(sides, facesOnward = false)
        check(onward.size == 1 && back.size == 1 && onward != back) { "facing onward it found $onward, and back $back" }
    }
})
