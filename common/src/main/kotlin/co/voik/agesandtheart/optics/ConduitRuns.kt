package co.voik.agesandtheart.optics

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3

/** The light down the middle of conduits as the fewest straight runs, rather than one for every arm. */
object ConduitRuns {
    data class Run(val from: Vec3, val to: Vec3)

    /** The runs along the arms each conduit in [arms] has, each from its middle to the side it is toward. */
    fun of(arms: Map<BlockPos, List<Direction>>): List<Run> = Direction.Axis.entries.flatMap { axis ->
        val halvesByLine = HashMap<BlockPos, MutableList<Int>>()
        for ((conduit, sides) in arms) {
            for (side in sides) {
                if (side.axis != axis) continue
                val isTheFarHalf = side.axisDirection == Direction.AxisDirection.POSITIVE
                halvesByLine.getOrPut(conduit.relative(axis, -conduit.get(axis))) { mutableListOf() } +=
                    conduit.get(axis) * 2 + if (isTheFarHalf) 1 else 0
            }
        }
        halvesByLine.flatMap { (line, halves) -> runsAlong(line, axis, halves.sorted()) }
    }

    /** [halves] of blocks along [line], counted from the world's middle and in order, joined wherever one follows another. */
    private fun runsAlong(line: BlockPos, axis: Direction.Axis, halves: List<Int>): List<Run> {
        fun at(half: Int) = Vec3.atCenterOf(line).with(axis, half / 2.0)
        val runs = mutableListOf<Run>()
        var start = halves.first()
        for ((half, next) in halves.zip(halves.drop(1) + null)) {
            if (next == half + 1) continue
            runs += Run(at(start), at(half + 1))
            if (next != null) start = next
        }
        return runs
    }
}
