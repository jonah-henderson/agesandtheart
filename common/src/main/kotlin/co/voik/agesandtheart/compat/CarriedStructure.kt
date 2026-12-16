package co.voik.agesandtheart.compat

import co.voik.agesandtheart.optics.Beam
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.SignalGetter
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo
import net.minecraft.world.level.material.FluidState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/**
 * Blocks carried through a level by something that is not the level, as a contraption of Create's carries them: each
 * still at a place among the rest, the whole of it anywhere and at any angle. Its own places are called here, and a
 * level's the world.
 */
interface CarriedStructure {
    /** The entity it is, which the server and its clients know by one id. */
    val carrier: Entity

    /** Its blocks by their places here, with what each block entity has saved. */
    val blocks: Map<BlockPos, StructureBlockInfo>

    fun toTheWorld(here: Vec3): Vec3

    fun fromTheWorld(there: Vec3): Vec3

    /** Puts [block] in place of the one where it says, on the server; [seen] where clients must be told of its state. */
    fun replace(block: StructureBlockInfo, seen: Boolean)

    /** [heading], a direction here, as the world has it. */
    fun turnedToTheWorld(heading: Vec3): Vec3 = toTheWorld(heading).subtract(toTheWorld(Vec3.ZERO))

    /** The world's box around [here], larger than it wherever the structure is turned. */
    fun aroundInTheWorld(here: AABB): AABB {
        val corners = listOf(here.minX, here.maxX).flatMap { x ->
            listOf(here.minY, here.maxY).flatMap { y -> listOf(here.minZ, here.maxZ).map { z -> toTheWorld(Vec3(x, y, z)) } }
        }
        return AABB(
            corners.minOf { it.x }, corners.minOf { it.y }, corners.minOf { it.z },
            corners.maxOf { it.x }, corners.maxOf { it.y }, corners.maxOf { it.z },
        )
    }
}

/** [structure]'s blocks read as a level's are, with nothing but air around them and no signal but their own. */
class CarriedBlocksView(private val structure: CarriedStructure) : SignalGetter {
    override fun getBlockState(pos: BlockPos): BlockState = structure.blocks[pos]?.state() ?: Blocks.AIR.defaultBlockState()
    override fun getFluidState(pos: BlockPos): FluidState = getBlockState(pos).fluidState
    override fun getBlockEntity(pos: BlockPos): BlockEntity? = null
    override fun getHeight(): Int = HEIGHT
    override fun getMinY(): Int = -HEIGHT / 2

    private companion object {
        /** Its places count from wherever it was picked up by, so they run as far below nought as above. */
        const val HEIGHT = 4096
    }
}

/** The structures being carried through each level, where something is installed that carries any. */
object CarriedStructures {

    /** What knows of them: the mod whose contraptions they are. */
    interface Source {
        /** Those in [level] reaching into [box], each where it is at [moment]. */
        fun near(level: Level, box: AABB, moment: Float): List<CarriedStructure>

        /** What [entity] is carrying, where it is one that carries, where it is at [moment]. */
        fun carriedBy(entity: Entity, moment: Float): CarriedStructure?
    }

    private var source: Source? = null

    fun knownFrom(source: Source) {
        this.source = source
    }

    /** Where a structure is at the end of the tick, which is where everything but drawing asks for it. */
    const val NOW = 1f

    /** [moment] is how far through the tick it is asked for, as a frame is drawn part way through one. */
    fun near(level: Level, box: AABB, moment: Float = NOW): List<CarriedStructure> = source?.near(level, box, moment).orEmpty()

    fun carriedBy(entity: Entity, moment: Float = NOW): CarriedStructure? = source?.carriedBy(entity, moment)

    /** How far along from [start] to [end] a beam meets the first carried block it does not pass, or null where none is. */
    fun whereABeamStops(level: Level, start: Vec3, end: Vec3): Double? =
        near(level, AABB(start, end)).mapNotNull { whereABeamStopsIn(it, start, end) }.minOrNull()

    private fun whereABeamStopsIn(structure: CarriedStructure, start: Vec3, end: Vec3): Double? {
        val from = structure.fromTheWorld(start)
        val to = structure.fromTheWorld(end)
        val view = CarriedBlocksView(structure)
        val stopped = BlockGetter.traverseBlocks<Double, Unit>(
            from, to, Unit,
            { _, at ->
                val state = view.getBlockState(at)
                if (state.isAir || Beam.passes(state, view, at)) null
                else state.getShape(view, at).clip(from, to, at.immutable())?.location?.distanceTo(from)
            },
            { NOWHERE },
        )
        return stopped.takeIf { it < NOWHERE }
    }

    private const val NOWHERE = Double.POSITIVE_INFINITY
}
