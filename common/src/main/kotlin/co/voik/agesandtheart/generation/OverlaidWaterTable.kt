package co.voik.agesandtheart.generation

import co.voik.agesandtheart.worldgen.Overlay
import co.voik.agesandtheart.worldgen.field.Spans
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.levelgen.Aquifer

/** Lazy so this file stays loadable without a bootstrapped registry. */
private val AIR: BlockState by lazy { Blocks.AIR.defaultBlockState() }

/**
 * Vanilla's water table under an underground cut into vanilla's rock, told what the overlay lays there.
 *
 * Vanilla's fill and its carvers both ask the water table what stands in every block they open, the carvers every block
 * a cave passes through but the uncarvable, air and water included. Vanilla's knows nothing of the overlay's chamber or
 * its lakes, so it answered water or lava in the chamber's open air, air in a lake, and air in the rock a lake stood on.
 * This answers for the overlay first and vanilla after:
 *
 * - in one of the underground's lakes, the lake;
 * - in the cut, air;
 * - under or beside a lake, rock, so it is not drained;
 * - water or lava under or beside the cut, rock, so it does not pour in.
 *
 * Rock is null, which the fill lays as its rock and the carvers leave as it stands. Where vanilla answers rock this
 * does too: the fill asks every block, solid or open, and the cut is written separately.
 *
 * **Asked twice over, against two grounds.** The cut stays [Overlay.CRUST] under each column's own ground, which the
 * fill is still laying when it asks; until [settleGround] the ground is the router's preliminary surface, and the cut
 * only made rock of, since whatever of that the cut does take it writes over. After, the cut is exactly the one
 * written, for the carvers. The ring of columns past the chunk's edge is
 * answered from the nearest column's ground, the next chunk's not being there to read.
 *
 * One per chunk being built, on one thread, as vanilla's own is.
 */
internal class OverlaidWaterTable(
    private val vanilla: Aquifer,
    private val overlay: Overlay,
    private val minX: Int,
    private val minZ: Int,
    private val estimatedGroundAt: (worldX: Int, worldZ: Int) -> Int,
) : Aquifer {

    private class Column(val cut: Spans, val lakes: List<Pair<BlockState, Spans>>) {
        val allLakes: Spans = lakes.fold(Spans.EMPTY) { all, (_, where) -> all.union(where) }
        fun lakeAt(y: Int): BlockState? = lakes.firstOrNull { (_, where) -> where.contains(y) }?.first
    }

    // Worked out at the first question rather than here: the noise chunk this is built in is not yet whole.
    private var columns: Array<Column>? = null
    private var isSettled = false
    private var lastAnswerWasOurs = false

    /** The cut and the lakes as they are laid, against each column's ground as it stands ([groundTopAt], local). */
    fun settleGround(groundTopAt: (localX: Int, localZ: Int) -> Int) {
        columns = columnsOver(groundTopAt)
        isSettled = true
    }

    override fun computeSubstance(worldX: Int, worldY: Int, worldZ: Int, density: Double): BlockState? {
        val vanillaSays = vanilla.computeSubstance(worldX, worldY, worldZ, density)
        val answer = when {
            vanillaSays == null -> null
            isSettled -> asLaid(worldX, worldY, worldZ, vanillaSays)
            else -> asItMayBeLaid(worldX, worldY, worldZ, vanillaSays)
        }
        lastAnswerWasOurs = answer !== vanillaSays
        return answer
    }

    override fun shouldScheduleFluidUpdate(): Boolean = !lastAnswerWasOurs && vanilla.shouldScheduleFluidUpdate()

    private fun asLaid(worldX: Int, worldY: Int, worldZ: Int, vanillaSays: BlockState): BlockState? {
        val here = columnAt(worldX, worldZ)
        here.lakeAt(worldY)?.let { return it }
        if (here.cut.contains(worldY)) return AIR
        if (holdsALakeIn(worldX, worldY, worldZ)) return null
        val isFluid = !vanillaSays.fluidState.isEmpty
        return if (isFluid && liesAgainstTheCut(worldX, worldY, worldZ)) null else vanillaSays
    }

    private fun asItMayBeLaid(worldX: Int, worldY: Int, worldZ: Int, vanillaSays: BlockState): BlockState? {
        val here = columnAt(worldX, worldZ)
        val isFluid = !vanillaSays.fluidState.isEmpty
        val isOursOrAgainstIt = here.cut.contains(worldY) || here.allLakes.contains(worldY) ||
            liesAgainstTheCut(worldX, worldY, worldZ)
        if (isFluid && isOursOrAgainstIt) return null
        return if (holdsALakeIn(worldX, worldY, worldZ)) null else vanillaSays
    }

    private fun liesAgainstTheCut(worldX: Int, worldY: Int, worldZ: Int): Boolean =
        columnAt(worldX, worldZ).cut.contains(worldY - 1) ||
            SIDES.any { (towardX, towardZ) -> columnAt(worldX + towardX, worldZ + towardZ).cut.contains(worldY) }

    private fun holdsALakeIn(worldX: Int, worldY: Int, worldZ: Int): Boolean =
        columnAt(worldX, worldZ).allLakes.contains(worldY + 1) ||
            SIDES.any { (towardX, towardZ) -> columnAt(worldX + towardX, worldZ + towardZ).allLakes.contains(worldY) }

    private fun columnAt(worldX: Int, worldZ: Int): Column {
        val ringX = (worldX - minX + 1).coerceIn(0, RING_SIDE - 1)
        val ringZ = (worldZ - minZ + 1).coerceIn(0, RING_SIDE - 1)
        val laid = columns ?: columnsOver { localX, localZ -> estimatedGroundAt(minX + localX, minZ + localZ) }.also { columns = it }
        return laid[ringX * RING_SIDE + ringZ]
    }

    private fun columnsOver(groundTopAt: (localX: Int, localZ: Int) -> Int): Array<Column> =
        Array(RING_SIDE * RING_SIDE) { index ->
            val localX = index / RING_SIDE - 1
            val localZ = index % RING_SIDE - 1
            val ground = groundTopAt(localX.coerceIn(0, CHUNK_WIDTH - 1), localZ.coerceIn(0, CHUNK_WIDTH - 1))
            val laid = overlay.beneathAt(minX + localX, minZ + localZ, ground)
            if (laid == null) {
                NOTHING
            } else {
                val lakes = laid.fluids
                val allLakes = lakes.fold(Spans.EMPTY) { all, (_, where) -> all.union(where) }
                Column(cut = laid.air.subtract(allLakes), lakes = lakes)
            }
        }

    companion object {
        private const val CHUNK_WIDTH = 16
        private const val RING_SIDE = CHUNK_WIDTH + 2
        private val SIDES = listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
        private val NOTHING = Column(Spans.EMPTY, emptyList())
    }
}
