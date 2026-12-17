package co.voik.agesandtheart.optics

import io.kotest.core.spec.style.FunSpec
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3

/** Light down conduits joined into straight runs ([ConduitRuns]): one for a straight line, through corners and gaps none. */
class ConduitRunsCheck : FunSpec({

    val alongX = listOf(Direction.WEST, Direction.EAST)

    test("a straight line of conduits is one run, wherever in the world it lies") {
        for (x in listOf(0, -20)) {
            val runs = ConduitRuns.of((0..<16).associate { BlockPos(x + it, 70, -3) to alongX })
            check(runs == listOf(ConduitRuns.Run(Vec3(x.toDouble(), 70.5, -2.5), Vec3(x + 16.0, 70.5, -2.5)))) { "$runs" }
        }
    }

    test("a corner is two runs meeting in the middle of its block, and a gap parts a line") {
        val corner = ConduitRuns.of(mapOf(BlockPos(0, 0, 0) to alongX, BlockPos(1, 0, 0) to listOf(Direction.WEST, Direction.UP)))
        check(corner.toSet() == setOf(
            ConduitRuns.Run(Vec3(0.0, 0.5, 0.5), Vec3(1.5, 0.5, 0.5)), ConduitRuns.Run(Vec3(1.5, 0.5, 0.5), Vec3(1.5, 1.0, 0.5)),
        )) { "$corner" }
        val parted = ConduitRuns.of(mapOf(BlockPos(0, 0, 0) to alongX, BlockPos(2, 0, 0) to alongX))
        check(parted.size == 2) { "$parted" }
    }
})
