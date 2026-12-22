package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.track.AnchorTurn
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import io.kotest.core.spec.style.FunSpec
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3
import kotlin.math.abs

/** Squaring an anchor to the world, as the key held while laying does: level, along the nearest of the four cardinals. */
class SquaringCheck : FunSpec({

    fun isAlong(aim: Vec3, axis: Vec3) = aim.normalize().subtract(axis).length() < 1.0e-6

    test("an aim squares to the nearest cardinal, level, or straight up or down") {
        val turn = AnchorTurn.NONE
        check(isAlong(turn.squaredToTheWorld(Vec3(0.3, 0.2, 1.0)).aimed(Vec3(0.3, 0.2, 1.0)), Vec3(0.0, 0.0, 1.0))) { "south" }
        check(isAlong(turn.squaredToTheWorld(Vec3(-1.0, -0.1, 0.4)).aimed(Vec3(-1.0, -0.1, 0.4)), Vec3(-1.0, 0.0, 0.0))) { "west" }
        check(isAlong(turn.squaredToTheWorld(Vec3(0.2, 1.0, 0.1)).aimed(Vec3(0.2, 1.0, 0.1)), Vec3(0.0, 1.0, 0.0))) { "up" }
        val rolledAndMoved = AnchorTurn(roll = 4, east = 3, up = -2, south = 5).squaredToTheWorld(Vec3(1.0, 0.0, 0.2))
        check(rolledAndMoved.roll == null && rolledAndMoved.offset == Vec3.ZERO) { "unrolled and through its middle: $rolledAndMoved" }
    }

    test("both ends of a span squared leave it along the axis, however the span runs between them") {
        val from = BlockPos(0, 64, 0)
        val to = BlockPos(7, 66, 12)
        val laid = (TrackNetwork(setOf(from, to), emptyList()).linked(from, to, Gauge.STANDARD) as TrackNetwork.Result.Done).value
        val squared = listOf(from, to).fold(laid) { network, anchor -> network.withTurn(anchor, network.turnOf(anchor).squaredToTheWorld(network.aimOf(anchor))) }
        for (anchor in listOf(from, to)) {
            val aim = squared.aimOf(anchor)
            val isOnACardinal = abs(aim.y) < 1.0e-6 && (abs(aim.x) < 1.0e-6 || abs(aim.z) < 1.0e-6)
            check(isOnACardinal) { "$anchor aims $aim" }
        }
    }
})
