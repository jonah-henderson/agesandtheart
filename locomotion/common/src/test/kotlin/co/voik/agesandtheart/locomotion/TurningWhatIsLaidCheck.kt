package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.track.AnchorTurn
import co.voik.agesandtheart.locomotion.track.Axis
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Leaving
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import io.kotest.core.spec.style.FunSpec
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.roundToInt
import net.minecraft.SharedConstants
import net.minecraft.core.BlockPos
import net.minecraft.server.Bootstrap
import net.minecraft.world.level.EmptyBlockGetter
import net.minecraft.world.phys.Vec3

/** Turning the anchor track is being laid to: every angle can be had, and a straight course may end either way. */
class TurningWhatIsLaidCheck : FunSpec({
    SharedConstants.tryDetectVersion()
    Bootstrap.bootStrap()
    val from = BlockPos(0, 80, 0)
    val lone = TrackNetwork(setOf(from), emptyList())
    val onFromTrack = TrackNetwork(setOf(from, BlockPos(0, 80, -10)), emptyList()).withLink(BlockPos(0, 80, -10), from, Gauge.STANDARD).first

    /** The way track laid to [to] arrives there with the new anchor turned as [turn] says, and the network it leaves. */
    fun arriving(to: BlockPos, turn: AnchorTurn): Pair<Vec3, TrackNetwork> {
        val laid = LayingPreview.of(lone, from, to, Gauge.STANDARD, turn, EmptyBlockGetter.INSTANCE, null, Leaving.FREE_SIDE)
        val link = laid.network.linksAt(to).single()
        return laid.network.outwardOf(link, to).reverse() to laid.network
    }

    fun pitchOf(way: Vec3) = Math.toDegrees(asin(way.y)).roundToInt()
    fun yawOf(way: Vec3) = Math.toDegrees(atan2(-way.x, way.z)).roundToInt()

    for (rise in listOf(4, 0, -4)) {
        test("track laid $rise blocks up pitches a step a press, over the top and all the way round, either way") {
            for (press in listOf(1, -1)) {
                val to = BlockPos(0, 80 + rise, 12)
                val turns = generateSequence(AnchorTurn.NONE) { it.turnedInStrides(Axis.PITCH, press, 3, arriving(to, it).second.aimOf(to)) }.drop(1).take(25).toList()
                val ways = turns.map { arriving(to, it).first }
                val pitches = ways.map(::pitchOf)
                val stepped = ways.zipWithNext { one, next -> Math.toDegrees(acos(one.dot(next).coerceIn(-1.0, 1.0))).roundToInt() }
                check(stepped.all { it == 15 }) { "$pitches stepped $stepped" }
                check(90 in pitches && -90 in pitches && ways.first().distanceTo(ways.last()) < 1.0e-3) { "$pitches" }
                val upsideDown = turns.map { abs(it.roll ?: 0) == Axis.ROLL.mostSteps }
                check(upsideDown.count { it } in 11..13 && !upsideDown.last()) { "$upsideDown" }
            }
        }
    }

    test("track laid yaws all the way round, a step a press") {
        val to = BlockPos(0, 80, 12)
        var turn = AnchorTurn.NONE
        val yaws = (1..24).map {
            turn = turn.turnedInStrides(Axis.YAW, 1, 1, arriving(to, turn).second.aimOf(to))
            yawOf(arriving(to, turn).first)
        }
        check(yaws.zipWithNext { one, next -> Math.floorMod(next - one, 360) }.all { it == 15 }) { "$yaws" }
    }

    for ((name, start) in mapOf("a lone anchor" to lone, "the end of track" to onFromTrack)) for (mode in LayingMode.entries.filter { it.isStraight }) {
        test("a ${mode.serializedName} course from $name ends either way, a quarter turn of its end apart") {
            for (target in listOf(BlockPos(9, 80, 20), BlockPos(-20, 83, 9), BlockPos(-2, 80, 2))) {
                fun course(turn: AnchorTurn) = StraightCourses.of(start, from, target, Gauge.STANDARD, mode, turn, EmptyBlockGetter.INSTANCE, null, Leaving.FREE_SIDE)
                val across = course(AnchorTurn.NONE)
                val along = course(AnchorTurn.NONE.turnedAQuarter(across.stops.last().heading))
                val across2 = course(AnchorTurn.NONE.turnedAQuarter(along.stops.last().heading))
                for (laid in listOf(across, along)) {
                    check(laid.problem == null) { "$target: ${laid.problem}" }
                    check(laid.end == target) { "ends at ${laid.end}, not $target" }
                }
                check(abs(across.stops.last().heading.dot(along.stops.last().heading)) < 1.0e-6) { "both end the same way" }
                check(across2.stops.map { it.at } == across.stops.map { it.at }) { "does not turn back again" }
            }
        }
    }
})
