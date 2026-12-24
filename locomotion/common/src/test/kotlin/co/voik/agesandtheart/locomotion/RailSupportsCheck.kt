package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.RailSupport
import co.voik.agesandtheart.locomotion.track.RailSupports
import co.voik.agesandtheart.locomotion.track.SupportGrip
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import co.voik.agesandtheart.locomotion.track.TrackPoint
import com.mojang.serialization.JsonOps
import io.kotest.core.spec.style.FunSpec
import net.minecraft.SharedConstants
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.Bootstrap
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3

/** Where rail supports go along a span, as `notes/rail-cars.md` rules them, and that the track lets them go with their span. */
class RailSupportsCheck : FunSpec({
    SharedConstants.tryDetectVersion()
    Bootstrap.bootStrap()

    fun laid(from: BlockPos, to: BlockPos): TrackNetwork =
        TrackNetwork(setOf(from, to), emptyList()).withLink(from, to, Gauge.STANDARD, holdsLaidTrack = false).first

    val start = BlockPos(0, 80, 0)
    val end = BlockPos(0, 80, 8)
    val level = laid(start, end)
    val link = level.links.single()

    test("a level span takes a support just beneath and just over each cell it passes through") {
        val places = RailSupports.placesAlong(Track(level.pointsOf(link)), Gauge.STANDARD)
        val beneath = places.filter { it.grip == SupportGrip.BOTTOM }.map { it.cell }.toSet()
        val over = places.filter { it.grip == SupportGrip.TOP }.map { it.cell }.toSet()
        check(beneath == (0..8).map { BlockPos(0, 79, it) }.toSet())
        check(over == (0..8).map { BlockPos(0, 81, it) }.toSet())
        val middle = places.first { it.cell == BlockPos(0, 79, 4) }
        check(middle.at.distanceTo(Vec3.atCenterOf(BlockPos(0, 80, 4))) < 0.05) { "a support grips the track over its cell's middle" }
    }

    test("beside two rails a support grips only the nearer, from the cell past it, and none stands off the track's end") {
        val frame = Track(level.pointsOf(link)).frameAt(4.0)
        val places = RailSupports.placesAlong(Track(level.pointsOf(link)), Gauge.STANDARD)
        val east = places.filter { it.grip == SupportGrip.EAST }.map { it.cell }.toSet()
        check(east == (0..8).map { BlockPos(2, 80, it) }.toSet())
        val held = RailSupports.heldBy(SupportGrip.EAST, Gauge.STANDARD, frame)
        check(frame.right.scale(held.rails.single().across).x > 0) { "the rail on its own side" }
        check(places.none { it.grip == SupportGrip.NORTH || it.grip == SupportGrip.SOUTH })
    }

    test("track straight up takes a support on each of its four sides, all the way up, and none under or over it") {
        val foot = BlockPos(0, 80, 0)
        val upright = TrackNetwork(setOf(foot, foot.above(8)), emptyList()).withLink(foot, foot.above(8), Gauge.ONE_RAIL, holdsLaidTrack = false).first
        val straightUp = Track(listOf(TrackPoint(Vec3.atCenterOf(foot), Vec3(0.0, 1.0, 0.0)), TrackPoint(Vec3.atCenterOf(foot.above(8)), Vec3(0.0, 1.0, 0.0))))
        val places = RailSupports.placesAlong(straightUp, Gauge.ONE_RAIL)
        for (side in Direction.Plane.HORIZONTAL) {
            val cells = places.filter { it.grip.away == side }.map { it.cell }.toSet()
            check(cells == (0..8).map { foot.above(it).relative(side) }.toSet()) { "on its $side" }
        }
        check(places.none { it.grip.away.axis.isVertical })
        val cell = foot.above(4).north()
        val supported = upright.withSupport(cell, RailSupport(upright.links.single().spanned, SupportGrip.NORTH))
        val saved = TrackNetwork.CODEC.encodeStart(JsonOps.INSTANCE, supported).getOrThrow()
        check(TrackNetwork.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().supports == supported.supports)
    }

    test("no support goes in a cell a sloping span passes through") {
        val sloping = laid(start, BlockPos(0, 84, 8))
        val track = Track(sloping.pointsOf(sloping.links.single()))
        val passedThrough = (0..400).map { BlockPos.containing(track.pointAt(track.length * it / 400)) }.toSet()
        check(RailSupports.placesAlong(track, Gauge.STANDARD).none { it.cell in passedThrough })
    }

    test("a support is kept through the codec, and let go of with its span") {
        val cell = BlockPos(0, 79, 4)
        val supported = level.withSupport(cell, RailSupport(link.spanned, SupportGrip.BOTTOM)).withSupportLook(cell, Blocks.STONE)
        val saved = TrackNetwork.CODEC.encodeStart(JsonOps.INSTANCE, supported).getOrThrow()
        val loaded = TrackNetwork.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow()
        check(loaded.supports == supported.supports)
        check(loaded.supports[cell]?.look == Blocks.STONE) { "its look is kept with it" }
        check(supported.withoutAnchor(end).supports.isEmpty()) { "its span went with the anchor" }
        check(supported.withTurn(start, supported.turnOf(start)).supports == supported.supports) { "a change that moves nothing keeps it" }
    }
})
