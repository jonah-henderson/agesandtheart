package co.voik.agesandtheart.optics

import co.voik.agesandtheart.compat.CarriedBlocksView
import co.voik.agesandtheart.compat.CarriedStructure
import co.voik.agesandtheart.compat.CarriedStructures
import co.voik.agesandtheart.content.RimeColour
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.ARGB
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.BeaconBeamBlock
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.Shapes
import java.util.Optional
import kotlin.math.abs

/**
 * One straight run of an aimed laser from [start] to [end], carrying [light]. [leaves] and [meets] are the ways out of
 * the faces its two ends lie on, each null where that end is in the open.
 */
data class AimedRun(val start: Vec3, val end: Vec3, val light: Light, val leaves: Vec3?, val meets: Vec3?) : LightRun {
    override val colour: Int get() = ARGB.opaque(light.colour.tint)
    override val diffuse: Boolean get() = false
    override val harm: Float get() = light.arc?.takeIf { light.harms }?.hurts ?: 0f
    override val burns: Boolean get() = light.burns
    override val daylight: Boolean get() = Daylight.isDaylight(light)
    override val strength: Int get() = BeamSegment.strengthOf(light)
    override fun ends(): Pair<Vec3, Vec3> = start to end
}

/** The level's block at [pos] an aimed laser ended against [at], coming in by its [face], with the [light] it had left. */
data class AimedHit(val pos: BlockPos, val face: Direction, val at: Vec3, val light: Light)

/** Where an aimed laser went, and the level's block it ended against, or null where it ended at anything else or nothing. */
data class AimedPath(val runs: List<AimedRun>, val hit: AimedHit?) {
    companion object {
        val DARK = AimedPath(emptyList(), null)
    }
}

/**
 * Following a laser that lies any way at all, as one from an emitter carried by a contraption does, where [Beam] keeps
 * to the middles of blocks. It passes and is coloured by what a [Beam] is, and is turned by a reflector as a true mirror
 * turns it, wherever on the mirror it lands and at whatever angle. A splitter, a merger or a rime crystal ends it.
 *
 * The blocks of contraptions are met as the level's are, so a laser can be turned by a reflector on board as well as one
 * set in the ground. Only the level's blocks are given its light or burnt.
 */
object AimedLaser {
    const val RANGE = 32.0

    private const val MOST_TURNS = 16
    private const val HALF = 0.5

    /** How far past where something happened to it a laser is taken up again, so the same thing does not happen twice. */
    private const val PAST_WHAT_HAPPENED = 1.0e-4

    /** The laser out of the [front] of the emitter at [from] among [structure]'s blocks, at the [moment] that is asked of. */
    fun trace(level: Level, structure: CarriedStructure, from: BlockPos, front: Direction, light: Light, moment: Float = CarriedStructures.NOW): AimedPath {
        val start = structure.toTheWorld(Vec3.atCenterOf(from).add(front.unitVec3.scale(HALF)))
        val heading = structure.turnedToTheWorld(front.unitVec3)
        return Tracing(level, moment).follow(start, heading, light, Cell(structure.carrier, from))
    }

    /** Gives what [path] ended against its light from [source], if that takes beams and it came in by a face that does. */
    fun deliver(level: ServerLevel, source: BlockPos, path: AimedPath) {
        val hit = path.hit ?: return
        val taker = level.getBlockEntity(hit.pos) as? TakesBeams ?: return
        taker.takeBeam(source, travelling = hit.face.opposite, hit.light, diffuse = false, until = level.gameTime + Beam.HELD_FOR)
    }

    /** One block, the level's own where [carrier] is null. */
    private data class Cell(val carrier: Entity?, val pos: BlockPos)

    private enum class Happens { ENDS, TURNS, IS_COLOURED }

    /**
     * Something happening to a laser [distance] along, at the block at [cell]: [face] is the one it comes in by, and
     * [facing] the way out of the surface it meets, both as the world has them.
     */
    private class Met(
        val happens: Happens,
        val cell: Cell,
        val state: BlockState,
        val distance: Double,
        val face: Direction,
        val facing: Vec3,
    )

    private class Tracing(private val level: Level, private val moment: Float) {

        fun follow(start: Vec3, heading: Vec3, light: Light, leaving: Cell): AimedPath {
            val runs = mutableListOf<AimedRun>()
            var from = start
            var along = heading.normalize()
            var lightNow = light
            var left: Cell? = leaving
            var leaves: Vec3? = along
            var rangeLeft = RANGE
            repeat(MOST_TURNS) {
                val to = from.add(along.scale(rangeLeft))
                val met = firstMet(from, to, lightNow, left)
                val inTheWay = firstInTheWay(from, to)
                if (inTheWay != null && (met == null || inTheWay < met.distance)) {
                    runs += AimedRun(from, from.add(along.scale(inTheWay)), lightNow, leaves, meets = null)
                    return AimedPath(runs, hit = null)
                }
                if (met == null) {
                    runs += AimedRun(from, to, lightNow, leaves, meets = null)
                    return AimedPath(runs, hit = null)
                }
                val at = from.add(along.scale(met.distance))
                runs += AimedRun(from, at, lightNow, leaves, met.facing.takeIf { met.happens == Happens.ENDS })
                when (met.happens) {
                    Happens.ENDS -> {
                        val isTheLevels = met.cell.carrier == null
                        return AimedPath(runs, if (isTheLevels) AimedHit(met.cell.pos, met.face, at, lightNow) else null)
                    }
                    Happens.TURNS -> {
                        along = along.subtract(met.facing.scale(2.0 * along.dot(met.facing))).normalize()
                        left = met.cell
                    }
                    Happens.IS_COLOURED -> {
                        lightNow = lightNow.copy(colour = stainOf(met.state) ?: lightNow.colour)
                        left = null
                    }
                }
                leaves = null
                from = at.add(along.scale(PAST_WHAT_HAPPENED))
                rangeLeft -= met.distance
                if (rangeLeft <= 0.0) return AimedPath(runs, hit = null)
            }
            return AimedPath(runs, hit = null)
        }

        private fun firstInTheWay(from: Vec3, to: Vec3): Double? =
            level.getEntities(null as Entity?, AABB(from, to)) { Beam.stopsBeams(it) }
                .mapNotNull { Beam.distanceInto(it.boundingBox, from, to) }
                .minOrNull()

        /** The first thing to happen to it between [from] and [to], among the level's blocks and those carried through it. */
        private fun firstMet(from: Vec3, to: Vec3, light: Light, left: Cell?): Met? {
            val amongTheLevels = firstMetAmong(level, carrier = null, from, to, light, left) { it }
            val amongCarried = CarriedStructures.near(level, AABB(from, to), moment).mapNotNull { structure ->
                firstMetAmong(
                    CarriedBlocksView(structure), structure.carrier, structure.fromTheWorld(from), structure.fromTheWorld(to), light, left,
                    structure::turnedToTheWorld,
                )
            }
            return (amongCarried + listOfNotNull(amongTheLevels)).minByOrNull { it.distance }
        }

        /** The same among [blocks] alone, [from] and [to] being places there and [toTheWorld] turning a direction there to the world's. */
        private fun firstMetAmong(
            blocks: BlockGetter, carrier: Entity?, from: Vec3, to: Vec3, light: Light, left: Cell?, toTheWorld: (Vec3) -> Vec3,
        ): Met? = BlockGetter.traverseBlocks<Optional<Met>, Unit>(
            from, to, Unit,
            { _, passing ->
                val pos = passing.immutable()
                val cell = Cell(carrier, pos)
                if (cell == left) null else metAt(blocks, cell, from, to, light, toTheWorld)?.let { Optional.of(it) }
            },
            { Optional.empty() },
        ).orElse(null)

        private fun metAt(blocks: BlockGetter, cell: Cell, from: Vec3, to: Vec3, light: Light, toTheWorld: (Vec3) -> Vec3): Met? {
            val pos = cell.pos
            val entered = Shapes.block().clip(from, to, pos) ?: return null
            fun met(happens: Happens, state: BlockState, at: Vec3, facing: Vec3) =
                Met(happens, cell, state, at.distanceTo(from), entered.direction, toTheWorld(facing))

            val isUnknown = cell.carrier == null && !level.isLoaded(pos)
            if (isUnknown) return met(Happens.ENDS, AIR, entered.location, entered.direction.unitVec3)
            val state = blocks.getBlockState(pos)
            if (state.isAir) return null
            if (state.block is ReflectorBlock) {
                val mirror = facingOf(state.getValue(ReflectorBlock.MIRROR))
                val onTheMirror = whereItMeets(mirror, pos, from, to)
                if (onTheMirror != null) return met(Happens.TURNS, state, onTheMirror, mirror)
            }
            if (Beam.passes(state, blocks, pos)) {
                val stain = stainOf(state)
                val isColoured = stain != null && stain != light.colour
                return if (isColoured) met(Happens.IS_COLOURED, state, entered.location, entered.direction.unitVec3) else null
            }
            val struck = state.getShape(blocks, pos).clip(from, to, pos) ?: return null
            return met(Happens.ENDS, state, struck.location, struck.direction.unitVec3)
        }

        private fun stainOf(state: BlockState): RimeColour? =
            (state.block as? BeaconBeamBlock)?.let { Light.nearestRimeColour(it.color.textureDiffuseColor) }

        /** The way out of the glass of a mirror joining [mirror]'s faces, which lies half way between them. */
        private fun facingOf(mirror: ReflectorBlock.Mirror): Vec3 = mirror.first.unitVec3.add(mirror.second.unitVec3).normalize()

        /** Where in the block at [pos] a line meets the front of a mirror through its middle [facing] that way, or null where it does not. */
        private fun whereItMeets(facing: Vec3, pos: BlockPos, from: Vec3, to: Vec3): Vec3? {
            val middle = Vec3.atCenterOf(pos)
            val line = to.subtract(from)
            val towardTheGlass = line.dot(facing)
            if (towardTheGlass >= 0.0) return null
            val share = middle.subtract(from).dot(facing) / towardTheGlass
            if (share !in 0.0..1.0) return null
            val at = from.add(line.scale(share))
            val aside = at.subtract(middle)
            val isInTheBlock = maxOf(abs(aside.x), abs(aside.y), abs(aside.z)) <= HALF
            return at.takeIf { isInTheBlock }
        }
    }

    private val AIR: BlockState get() = Blocks.AIR.defaultBlockState()
}
