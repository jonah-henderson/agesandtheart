package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.Squared
import co.voik.agesandtheart.locomotion.body.StopPlateBlock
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
import net.minecraft.world.level.LevelHeightAccessor
import net.minecraft.world.level.block.Blocks

/** A car stands at a dock with the same part of it there that was over the dock it was made at, whichever way it comes. */
class RestingPlacesCheck : FunSpec({
    SharedConstants.tryDetectVersion()
    Bootstrap.bootStrap()

    val gauge = Gauge.STANDARD
    val start = BlockPos(0, 80, 0)
    val dock = BlockPos(0, 80, 30)
    val end = BlockPos(0, 80, 60)
    val network = TrackNetwork(setOf(start, dock, end), emptyList())
        .withLink(start, dock, gauge, holdsLaidTrack = false).first
        .withLink(dock, end, gauge, holdsLaidTrack = false).first
    val mounting = Mounting(gauge, Direction.DOWN)
    val chain = checkNotNull(network.chainThrough(start)?.startingAt(start))
    val track = network.trackOf(chain)
    val world = LevelHeightAccessor.create(-64, 384)
    val bogey = unregisteredBogey(gauge).mountedState(mounting.rail, mounting.trackAxis)

    val plate = unregistered("plate_for_a_check", ::StopPlateBlock).defaultBlockState()

    /** A car whose floor, bogeys and stop plates are in these cells along its track, its front toward the lesser. */
    fun bodyOf(floor: IntRange, bogeys: List<Int>, plates: List<Int> = emptyList()) = CarBody(
        floor.associate { BlockPos(0, 1, it) to Blocks.OAK_PLANKS.defaultBlockState() } + bogeys.associate { BlockPos(0, 0, it) to bogey } +
            plates.associate { BlockPos(0, 2, it) to plate },
    )

    /** The block that [body]'s own origin comes to rest at, bound for [anchor]. */
    fun originAt(body: CarBody, anchor: BlockPos, facesOnward: Boolean, isOnward: Boolean, platform: List<BlockPos> = emptyList()): BlockPos? {
        val line = RailLine(1, listOf(Leg(chain.anchors, track, mounting)), Pace.SMOOTH, CarState(facesOnward = facesOnward), body = LineBody(0, body.holdings, emptyList()))
        val stop = Bound(0, track.distanceToPoint(chain.anchors.indexOf(anchor)))
        val resting = RestingPlaces.at(line, body, stop, isOnward, world, platform)
        return Squared.of(line.copy(car = CarState(facesOnward = facesOnward, standingAt = resting.at)).poseAt(0.0), body)?.origin
    }

    test("what was over the dock it was made at is there again, either way it comes, turned round or not, and of any length") {
        val cars = listOf(bodyOf(-2..2, listOf(0)), bodyOf(-1..2, listOf(0)), bodyOf(-3..2, listOf(-2, 1)), bodyOf(0..5, listOf(1, 4)))
        for (body in cars) for (facesOnward in listOf(true, false)) for (isOnward in listOf(true, false)) {
            val origin = originAt(body, dock, facesOnward, isOnward)
            check(origin == dock) { "a car over ${body.box} facing onward $facesOnward and going onward $isOnward stood at $origin" }
        }
    }

    test("no bogey leaves the end of the track, though the car's blocks reach past it") {
        val hangsOver = bodyOf(-4..2, listOf(0))
        check(originAt(hangsOver, end, facesOnward = true, isOnward = true) == end)
        val bogeyAhead = bodyOf(-4..2, listOf(-3, 0))
        check(originAt(bogeyAhead, end, facesOnward = true, isOnward = true) == end.north(3))
    }

    test("its foremost plate the way it comes meets the platform's foremost, past the dock where that lies past it") {
        val body = bodyOf(-4..5, listOf(-3, 4), plates = listOf(-3, 4))
        val platform = listOf(BlockPos(3, 81, 24), BlockPos(3, 81, 31), BlockPos(-3, 81, 42))
        fun platesAt(facesOnward: Boolean, isOnward: Boolean): Set<Int> {
            val origin = checkNotNull(originAt(body, dock, facesOnward, isOnward, platform))
            return body.stopPlates.map { if (facesOnward) origin.z - it.z else origin.z + it.z }.toSet()
        }
        for (facesOnward in listOf(true, false)) {
            check(platesAt(facesOnward, isOnward = true).max() == 42) { "going onward, facing onward $facesOnward: ${platesAt(facesOnward, true)}" }
            check(platesAt(facesOnward, isOnward = false).min() == 24) { "going back, facing onward $facesOnward: ${platesAt(facesOnward, false)}" }
        }
        check(originAt(bodyOf(-2..2, listOf(0)), dock, facesOnward = true, isOnward = true, platform) == dock) { "a car with no plates lined up with the platform's" }
    }

    test("a car no longer reaching where it was made over a dock stands with its bogey nearest its middle there") {
        val body = bodyOf(3..9, listOf(3, 6, 9))
        check(originAt(body, dock, facesOnward = true, isOnward = true) == dock.south(6))
    }
})
