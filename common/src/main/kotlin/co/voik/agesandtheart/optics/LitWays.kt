package co.voik.agesandtheart.optics

import co.voik.agesandtheart.content.RimeCrystalBlock
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.ARGB
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.util.WeakHashMap

/**
 * Where light can be ridden ([LightPulse]): from a block to the one beside it wherever a laser of a full light crosses
 * between them, or conduits carrying one join. Either way along, whichever way the light itself goes, so nobody has to be
 * told which that is (Jonah). Unfocused light carries nobody.
 *
 * A reflector turns whoever rides into it. A splitter, a merger, a rime crystal, an emitter, a receiver and a conduit lead
 * on by every lit side that takes or gives light, and the rider chooses; a station does as a conduit does, but for the
 * half of it nothing else is joined to. A shining dispersion lens is come into at its back and led on from by nothing: it
 * throws whoever comes ([LightPulse]).
 *
 * Asked of what is [loaded], for whoever is in it, or of what is [remembered] too, for where it leads; or of what is
 * [laidOut], for where it would lead were all of it lit.
 */
class LitWays private constructor(
    private val level: ServerLevel,
    val blocks: BlockGetter,
    private val isKnown: (BlockPos) -> Boolean,
    /** Whether each conduit asked about is somebody's, whose line is to be kept worked ([LevelLight.ridden]). */
    private val isRidden: Boolean,
    /** Whether a way counts though no light is on it, or a conduit on it is shut. */
    private val countsTheDark: Boolean,
    private val laserAcross: (BlockPos, Direction) -> Int?,
) {

    /** The ways on from [cell] for whoever came into it [travelling], never back. */
    fun onwardFrom(cell: BlockPos, travelling: Direction): List<Direction> {
        val state = blocks.getBlockState(cell)
        val ways = when {
            state.block is ReflectorBlock -> listOfNotNull(ReflectorBlock.turn(state, travelling))
            joinsItsSides(state) -> Direction.entries.filter { it != travelling.opposite }
            else -> listOf(travelling)
        }
        return ways.filter { isAWay(cell, it) && !endsInItsOtherHalf(cell, state, it) }
    }

    /** The ways on for whoever starts from the station at [station]. */
    fun outOf(station: BlockPos): List<Direction> {
        val state = blocks.getBlockState(station)
        return Direction.entries.filter { isAWay(station, it) && !endsInItsOtherHalf(station, state, it) }
    }

    /** Whether the way [toward] from a station's half at [cell] leads into its other half and no further. */
    private fun endsInItsOtherHalf(cell: BlockPos, state: BlockState, toward: Direction): Boolean {
        val half = cell.relative(toward)
        if (!LightStationBlock.isItsOtherHalf(state, toward, blocks.getBlockState(half))) return false
        return Direction.entries.none { it != toward.opposite && isAWay(half, it) }
    }

    /**
     * The next place light divides straight ahead of whoever is in [cell] going [travelling], [cell] itself among them, and
     * the ways on from it; null where it turns, ends or runs on [within] blocks first.
     */
    fun nextDivide(cell: BlockPos, travelling: Direction, within: Int): Pair<BlockPos, List<Direction>>? {
        var at = cell
        repeat(within + 1) {
            val onward = onwardFrom(at, travelling)
            if (onward.size > 1) return at to onward
            if (onward.singleOrNull() != travelling) return null
            at = at.relative(travelling)
        }
        return null
    }

    private fun isAWay(cell: BlockPos, toward: Direction): Boolean {
        if (!countsTheDark) return isLit(cell, toward)
        val isByConduit = listOf(cell, cell.relative(toward)).any { OpticalConduitBlock.isLaidThrough(blocks.getBlockState(it)) }
        return mayPass(cell, toward) && (isByConduit || laserAcross(cell, toward) != null)
    }

    /** Whether a full light passes between [cell] and the block [toward] it, either way. */
    fun isLit(cell: BlockPos, toward: Direction): Boolean = colourBetween(cell, toward) != null

    /** The colour of the light passing between [cell] and the block [toward] it, or null where none can be ridden. */
    fun colourBetween(cell: BlockPos, toward: Direction): Int? {
        if (!mayPass(cell, toward)) return null
        val next = cell.relative(toward)
        val conduit = listOf(cell, next).firstOrNull { OpticalConduitBlock.isLaidThrough(blocks.getBlockState(it)) }
        if (conduit != null) {
            if (isRidden) LevelLight.of(level).ridden(level, conduit)
            return LightNetworks.carriedIn(level, conduit)?.takeIf { it.isStrongEnough }?.let { ARGB.opaque(it.colour.tint) }
        }
        return laserAcross(cell, toward)
    }

    /** Whether light lit or not could pass between [cell] and the block [toward] it: open, or joined there. */
    fun mayPass(cell: BlockPos, toward: Direction): Boolean {
        val next = cell.relative(toward)
        if (!isKnown(next)) return false
        val state = blocks.getBlockState(cell)
        val nextState = blocks.getBlockState(next)
        return when {
            OpticalConduitBlock.isLaidThrough(state) -> isJoined(state, toward, nextState)
            OpticalConduitBlock.isLaidThrough(nextState) -> isJoined(nextState, toward.opposite, state)
            else -> takesALaserAt(cell, state, toward) && takesALaserAt(next, nextState, toward.opposite)
        }
    }

    private fun isJoined(conduit: BlockState, toward: Direction, beside: BlockState): Boolean {
        val isShut = !OpticalConduitBlock.runsLight(conduit) ||
            (OpticalConduitBlock.isLaidThrough(beside) && !OpticalConduitBlock.runsLight(beside))
        val isBlocked = isShut && !countsTheDark
        val isADarkLens = beside.block is DispersionLensBlock && !DispersionLensBlock.isShining(beside)
        return !isBlocked && !isADarkLens && OpticalConduitBlock.joins(conduit, toward, beside)
    }

    /** Whether a laser may come or go by the [face] of what stands at [pos]. */
    private fun takesALaserAt(pos: BlockPos, state: BlockState, face: Direction): Boolean = when (state.block) {
        is ReflectorBlock -> state.getValue(ReflectorBlock.MIRROR).let { face == it.first || face == it.second }
        is BeamSplitterBlock, is BeamMergerBlock -> OpticPorts.of(state).any { it.face == face }
        is RimeCrystalBlock -> face != state.getValue(BlockStateProperties.FACING).opposite
        is AstriteEmitterBlock -> true
        is DispersionLensBlock -> DispersionLensBlock.isShining(state) && face == DispersionLensBlock.conduitSide(state)
        is BeamReceiverBlock -> face == state.getValue(BeamReceiverBlock.FACING)
        else -> Beam.passes(state, blocks, pos)
    }

    /** Whether what [state] is leads on by any of its lit sides, rather than straight through. */
    private fun joinsItsSides(state: BlockState): Boolean = when (state.block) {
        is BeamSplitterBlock, is BeamMergerBlock, is RimeCrystalBlock, is AstriteEmitterBlock, is BeamReceiverBlock,
        is OpticalConduitBlock, is CapacitorBlock, is LightStationBlock,
        -> true
        else -> false
    }

    companion object {
        /** One source's lasers of a full light, as they were at [seenAt]. */
        private class Shone(val lasers: List<BeamSegment>, val seenAt: Long)

        /** Every source's in each level. Read and written on the server thread only. */
        private val shining = WeakHashMap<Level, HashMap<BlockPos, Shone>>()

        /** Told of every [path] as it is sent out from [source], each tick it is. */
        fun sentOut(level: ServerLevel, source: BlockPos, path: BeamPath) {
            val lasers = path.segments.filter { !it.diffuse && it.strength > 0 }
            val inLevel = shining.getOrPut(level) { HashMap() }
            if (lasers.isEmpty()) inLevel.remove(source) else inLevel[source.immutable()] = Shone(lasers, level.gameTime)
        }

        private fun lasersIn(level: ServerLevel): Sequence<BeamSegment> {
            val inLevel = shining[level] ?: return emptySequence()
            // A source broken or unloaded sends nothing more, not even to say so.
            inLevel.values.removeIf { it.seenAt < level.gameTime - KEPT_FOR }
            return inLevel.values.asSequence().flatMap { it.lasers }
        }

        /** A laser that can be ridden passing through [body], and the point on its line nearest the middle of it. */
        fun laserThrough(level: ServerLevel, body: AABB, isWanted: (BeamSegment) -> Boolean): Pair<BeamSegment, Vec3>? =
            lasersIn(level).filter(isWanted).firstNotNullOfOrNull { laser ->
                val (start, end) = laser.ends()
                if (!AABB(start, end).inflate(REACHES_PAST_ITS_LINE).intersects(body)) return@firstNotNullOfOrNull null
                val along = laser.direction.unitVec3
                val nearest = body.center.subtract(start).dot(along).coerceIn(0.0, laser.length.toDouble())
                laser to start.add(along.scale(nearest))
            }

        /** The ways through what is loaded in [level], which is all anybody can be carried through. */
        fun loaded(level: ServerLevel): LitWays =
            LitWays(level, level, level::isLoaded, isRidden = true, countsTheDark = false) { cell, toward ->
                lasersIn(level).firstOrNull { it.crosses(cell, toward) }?.colour
            }

        /**
         * The ways through everything in [level], as it is remembered where it is not loaded. Every laser is laid out once
         * first, so this is for following many ways at one moment and not for keeping.
         */
        fun remembered(level: ServerLevel): LitWays =
            over(level, OpticsView(level, OpticsMap.of(level)), lasersIn(level), countsTheDark = false)

        /** The same as it would be were everything in [level] lit and no conduit shut. */
        fun laidOut(level: ServerLevel): LitWays {
            val map = OpticsMap.of(level)
            val view = OpticsView(level, map)
            return over(level, view, map.lasersWereAllLit(view).asSequence(), countsTheDark = true)
        }

        private fun over(level: ServerLevel, view: OpticsView, lasers: Sequence<BeamSegment>, countsTheDark: Boolean): LitWays {
            val crossed = HashMap<Pair<BlockPos, Direction>, Int>()
            for (laser in lasers) {
                for (along in laser.shiftedStart.toInt() - 1..(laser.shiftedStart + laser.length).toInt() + 1) {
                    val cell = laser.from.relative(laser.direction, along)
                    if (laser.crosses(cell, laser.direction)) crossed[cell to laser.direction] = laser.colour
                }
            }
            return LitWays(level, view, view::isKnown, isRidden = false, countsTheDark) { cell, toward ->
                crossed[cell to toward] ?: crossed[cell.relative(toward) to toward.opposite]
            }
        }

        /** How long a source's lasers are kept without its saying so again: long enough for one that ticks later than asked. */
        private const val KEPT_FOR = 1L
    }
}

/** Whether this laser crosses from [cell] to the block [toward] it, whichever way it shines itself. */
fun BeamSegment.crosses(cell: BlockPos, toward: Direction): Boolean {
    if (toward.axis != direction.axis) return false
    val offset = cell.subtract(from)
    val isOnItsLine = Direction.Axis.entries.all { it == direction.axis || offset.get(it) == 0 }
    if (!isOnItsLine) return false
    val blocksAlong = offset.get(direction.axis) * direction.axisDirection.step
    val between = blocksAlong + if (toward == direction) HALF_A_BLOCK else -HALF_A_BLOCK
    return between >= shiftedStart - CROSSES_WITHIN && between <= shiftedStart + length + CROSSES_WITHIN
}

private const val HALF_A_BLOCK = 0.5f

/** What a laser may fall short of the side between two blocks by and still cross it: rounding, and no more. */
private const val CROSSES_WITHIN = 0.01f
