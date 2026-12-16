package co.voik.agesandtheart.optics

import co.voik.agesandtheart.compat.CarriedStructures
import co.voik.agesandtheart.content.RimeCrystalBlock
import co.voik.agesandtheart.location
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.Registries
import net.minecraft.server.level.ServerLevel
import net.minecraft.tags.TagKey
import net.minecraft.util.ARGB
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntitySelector
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.vehicle.VehicleEntity
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.BeaconBeamBlock
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/**
 * One straight run of light in one colour, lying any way, as it is felt, heard and drawn. A [diffuse] one is unfocused
 * rather than a laser; an armed one carries what it hurts a hit as [harm], which is 0 where it hurts nothing; one that
 * [burns] burns through what it ends against; a [daylight] one burns what daylight burns ([Daylight]). [strength] is how
 * many full lights it carries as it is drawn.
 */
interface LightRun {
    val colour: Int
    val diffuse: Boolean
    val harm: Float
    val burns: Boolean
    val daylight: Boolean
    val strength: Int

    /** Where it starts and ends in the world. */
    fun ends(): Pair<Vec3, Vec3>
}

/** Every [T] standing in [run], or within a hair of it, that is [wanted]. */
inline fun <reified T : Entity> ServerLevel.standingIn(run: LightRun, noinline wanted: (T) -> Boolean = { true }): List<T> {
    val (start, end) = run.ends()
    return getEntitiesOfClass(T::class.java, AABB(start, end).inflate(REACHES_PAST_ITS_LINE)) { entity ->
        val reached = entity.boundingBox.inflate(REACHES_PAST_ITS_LINE)
        (reached.contains(start) || reached.clip(start, end).isPresent) && wanted(entity)
    }
}

/** How far either side of its line a run of light is felt. */
const val REACHES_PAST_ITS_LINE = 0.25

/**
 * One straight run of a beam, in one colour: from [shiftedStart] blocks along [direction] past the centre of [from],
 * for [length] blocks. A [diffuse] one is a collector's unfocused light rather than a laser; an armed one carries what
 * it hurts a hit as [harm], which is 0 where it hurts nothing ([Light.harms]); a [daylight] one burns what daylight
 * burns ([Daylight]). [strength] is how many full lights it carries as it is drawn: 0 below one, and never more than
 * [MOST_STRENGTH_SHOWN], however much more it carries.
 */
data class BeamSegment(
    val from: BlockPos,
    val direction: Direction,
    val shiftedStart: Float,
    val length: Float,
    override val colour: Int,
    override val diffuse: Boolean = false,
    override val harm: Float = 0f,
    /** Whether it burns through what it ends against: armed by charged crystal. */
    override val burns: Boolean = false,
    override val daylight: Boolean = false,
    override val strength: Int = 1,
) : LightRun {
    override fun ends(): Pair<Vec3, Vec3> {
        val along = direction.unitVec3
        val start = Vec3.atCenterOf(from).add(along.scale(shiftedStart.toDouble()))
        return start to start.add(along.scale(length.toDouble()))
    }

    companion object {
        const val MOST_STRENGTH_SHOWN = 5

        /** How many full lights [light] is drawn as. */
        fun strengthOf(light: Light): Int = (light.intensity / Light.FULL).coerceIn(0, MOST_STRENGTH_SHOWN)

        val CODEC: Codec<BeamSegment> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.fieldOf("from").forGetter(BeamSegment::from),
                Direction.CODEC.fieldOf("direction").forGetter(BeamSegment::direction),
                Codec.FLOAT.fieldOf("shifted_start").forGetter(BeamSegment::shiftedStart),
                Codec.FLOAT.fieldOf("length").forGetter(BeamSegment::length),
                Codec.INT.fieldOf("colour").forGetter(BeamSegment::colour),
                Codec.BOOL.optionalFieldOf("diffuse", false).forGetter(BeamSegment::diffuse),
                Codec.FLOAT.optionalFieldOf("harm", 0f).forGetter(BeamSegment::harm),
                Codec.BOOL.optionalFieldOf("burns", false).forGetter(BeamSegment::burns),
                Codec.BOOL.optionalFieldOf("daylight", false).forGetter(BeamSegment::daylight),
                Codec.INT.optionalFieldOf("strength", 1).forGetter(BeamSegment::strength),
            ).apply(instance, ::BeamSegment)
        }
    }
}

/** A beam arriving at the block at [pos], travelling [travelling], as [light]; [diffuse] where it is unfocused. */
data class BeamHit(val pos: BlockPos, val travelling: Direction, val light: Light, val diffuse: Boolean)

/** Where a beam went, branching at splitters, and the blocks its branches ended against. */
data class BeamPath(val segments: List<BeamSegment>, val hits: List<BeamHit>) {
    companion object {
        val DARK = BeamPath(emptyList(), emptyList())
    }
}

/** A block entity sending out a beam, kept on both sides to be drawn. */
interface ShinesABeam {
    val path: BeamPath
}

/** A block entity a beam can end at and give its light to. */
interface TakesBeams {
    /**
     * A beam from [source] reached it travelling [travelling], as [light], to count until the game time [until];
     * [diffuse] where it is unfocused.
     */
    fun takeBeam(source: BlockPos, travelling: Direction, light: Light, diffuse: Boolean, until: Long)
}

/** What a beam is followed through: a level's blocks and whatever moves among them, or blocks as they are remembered. */
interface BeamGround {
    val blocks: BlockGetter

    /** Whether what stands at [pos] can be told, which a beam goes no further than. */
    fun isKnown(pos: BlockPos): Boolean

    /** How far from [start] toward [end] the first thing that moves stands in the way, or null where none does. */
    fun firstInTheWay(start: Vec3, end: Vec3): Double? = null
}

/** [level] as it is now. */
private class LoadedGround(private val level: Level) : BeamGround {
    override val blocks: BlockGetter get() = level

    override fun isKnown(pos: BlockPos): Boolean = level.isLoaded(pos)

    override fun firstInTheWay(start: Vec3, end: Vec3): Double? {
        val inTheWay = level.getEntities(null as Entity?, AABB(start, end)) { Beam.stopsBeams(it) }
        val stops = inTheWay.mapNotNull { Beam.distanceInto(it.boundingBox, start, end) } +
            listOfNotNull(CarriedStructures.whereABeamStops(level, start, end))
        return stops.minOrNull()
    }
}

/**
 * Following a beam: on through air, what has no collision and glass, set to the colour of stained glass it passes,
 * turned by reflectors, divided by splitters, a laser refracted every way by a rime crystal, and stopped by anything
 * else, which it gives its light to if that block takes beams. A creature, a player, an armour stand, a boat or a
 * minecart in the way stops it short, as does a block carried by one of Create's contraptions, and nothing past it is
 * reached.
 */
object Beam {
    /** What a beam passes as it passes glass, besides what has no collision at all. */
    val LETS_BEAMS_THROUGH: TagKey<Block> = TagKey.create(Registries.BLOCK, "lets_beams_through".location())

    /** What stops a beam though it would otherwise pass: tinted glass, which is for keeping light out. */
    val STOPS_BEAMS: TagKey<Block> = TagKey.create(Registries.BLOCK, "stops_beams".location())

    /**
     * How long what a beam reached keeps its light, in ticks. Every beam is followed again each tick, and one tick more
     * covers a block that ticks before the source feeding it.
     */
    const val HELD_FOR = 1L

    /** How many blocks a laser goes from what focused it, its corners included, and how many unfocused light does. */
    const val LASER_RANGE = 32
    const val DIFFUSE_RANGE = 16

    private const val MOST_TURNS = 16

    /** How many times one beam may divide, however its splitters are laid, loops among them included. */
    private const val MOST_BRANCHES = 64
    private const val HALF = 0.5f

    /**
     * How far in from its receiving face a receiver's inner astrite surface lies, past its raised lens, in blocks: where a
     * beam into it ends.
     */
    const val RECEIVER_SURFACE_INSET = 0.25f

    /**
     * Where a beam stops at something in its way is rounded down to this fraction of a block, so a creature moving in
     * it changes the beam, and what clients are sent, less often.
     */
    private const val STOPS_TO_A = 16f

    /**
     * The beam leaving [source] toward [facing] as [light], reaching [range] blocks along each of its branches, from its
     * face, or from its middle where it [startsInTheMiddle].
     */
    fun trace(
        level: Level,
        source: BlockPos,
        facing: Direction,
        light: Light,
        range: Int,
        diffuse: Boolean,
        startsInTheMiddle: Boolean = false,
    ): BeamPath = trace(LoadedGround(level), source, facing, light, range, diffuse, startsInTheMiddle)

    /** The same through [ground], which may be one nobody has loaded. */
    fun trace(
        ground: BeamGround,
        source: BlockPos,
        facing: Direction,
        light: Light,
        range: Int,
        diffuse: Boolean,
        startsInTheMiddle: Boolean = false,
    ): BeamPath {
        val tracing = Tracing(ground, diffuse)
        tracing.follow(source, facing, if (startsInTheMiddle) 0f else HALF, light, range, MOST_TURNS)
        return BeamPath(tracing.segments, tracing.hits)
    }

    /** Gives the light of each of [path]'s branches from [source] to whatever it ended against, if that takes beams. */
    fun deliver(level: ServerLevel, source: BlockPos, path: BeamPath) {
        LitWays.sentOut(level, source, path)
        for (hit in path.hits) {
            val taker = level.getBlockEntity(hit.pos) as? TakesBeams ?: continue
            taker.takeBeam(source, hit.travelling, hit.light, hit.diffuse, level.gameTime + HELD_FOR)
        }
    }

    /** One beam being followed, and every branch it has put down so far. */
    private class Tracing(val ground: BeamGround, val diffuse: Boolean) {
        val segments = mutableListOf<BeamSegment>()
        val hits = mutableListOf<BeamHit>()
        private var branchesLeft = MOST_BRANCHES

        /**
         * How far along a run of [length] blocks, from [shiftedStart] past the centre of [from] toward [direction], the
         * first thing in its way stands, or null where nothing is.
         */
        fun firstInTheWay(from: BlockPos, direction: Direction, shiftedStart: Float, length: Float): Float? {
            val along = direction.unitVec3
            val start = Vec3.atCenterOf(from).add(along.scale(shiftedStart.toDouble()))
            val end = start.add(along.scale(length.toDouble()))
            val nearest = ground.firstInTheWay(start, end) ?: return null
            return (nearest.toFloat() * STOPS_TO_A).toInt() / STOPS_TO_A
        }

        /**
         * One branch, from [shiftedStart] blocks past the centre of [from] toward [facing], until it ends, runs out of
         * [range], or divides at a splitter into two that are followed in turn.
         */
        fun follow(from: BlockPos, facing: Direction, shiftedStart: Float, light: Light, range: Int, turns: Int) {
            var direction = facing
            var segmentFrom = from
            var segmentShift = shiftedStart
            var lightNow = light
            var at = from
            var turnsLeft = turns

            /**
             * Lays the run so far down to [endShift] past the centre of [endBlock], or only as far as the first thing in
             * its way, and whether something was.
             */
            fun close(endBlock: BlockPos, endShift: Float): Boolean {
                val blocksBetween = (endBlock.x - segmentFrom.x) * direction.stepX +
                    (endBlock.y - segmentFrom.y) * direction.stepY +
                    (endBlock.z - segmentFrom.z) * direction.stepZ
                val length = blocksBetween + endShift - segmentShift
                if (length <= 0f) return false
                val stoppedAfter = firstInTheWay(segmentFrom, direction, segmentShift, length)
                segments += BeamSegment(
                    segmentFrom,
                    direction,
                    segmentShift,
                    stoppedAfter ?: length,
                    ARGB.opaque(lightNow.colour.tint),
                    diffuse,
                    lightNow.arc?.takeIf { lightNow.harms }?.hurts ?: 0f,
                    lightNow.burns,
                    Daylight.isDaylight(lightNow),
                    BeamSegment.strengthOf(lightNow),
                )
                return stoppedAfter != null
            }

            fun endAgainst(block: BlockPos, endShift: Float = -HALF) {
                if (!close(block, endShift)) hits += BeamHit(block, direction, lightNow, diffuse)
            }

            for (step in 1..range) {
                val next = at.relative(direction)
                if (!ground.isKnown(next)) break
                val state = ground.blocks.getBlockState(next)
                val block = state.block
                when {
                    block is ReflectorBlock -> {
                        val turnedTo = ReflectorBlock.turn(state, direction)
                        if (turnedTo == null || turnsLeft <= 0) return endAgainst(next)
                        if (close(next, 0f)) return
                        turnsLeft--
                        direction = turnedTo
                        segmentFrom = next
                        segmentShift = 0f
                    }
                    block is BeamSplitterBlock -> {
                        val waysOut = BeamSplitterBlock.waysOut(state, direction)
                        if (waysOut == null || turnsLeft <= 0 || branchesLeft <= 0) return endAgainst(next)
                        if (close(next, 0f)) return
                        branchesLeft--
                        val half = lightNow.sharedBetween(waysOut.size)
                        if (half.intensity <= 0) return
                        for (way in waysOut) follow(next, way, 0f, half, range - step, turnsLeft - 1)
                        return
                    }
                    block is RimeCrystalBlock && !diffuse -> {
                        val waysOut = refractedOutOf(state, direction)
                        if (waysOut.isEmpty() || turnsLeft <= 0 || branchesLeft <= 0) return endAgainst(next)
                        if (close(next, 0f)) return
                        branchesLeft--
                        val each = lightNow.refractedInto(waysOut.size, block.colour)
                        for (way in waysOut) follow(next, way, 0f, each, range - step, turnsLeft - 1)
                        return
                    }
                    block is BeamMergerBlock && !OpticPorts.refuses(state, direction) -> return endAgainst(next, 0f)
                    block is BeamReceiverBlock && BeamReceiverBlock.takesBeamTravelling(state, direction) ->
                        return endAgainst(next, RECEIVER_SURFACE_INSET - HALF)
                    block is BeaconBeamBlock && passes(state, ground.blocks, next) -> {
                        val stained = Light.nearestRimeColour(block.color.textureDiffuseColor)
                        if (stained != lightNow.colour) {
                            if (close(next, -HALF)) return
                            lightNow = lightNow.copy(colour = stained)
                            segmentFrom = next
                            segmentShift = -HALF
                        }
                    }
                    !passes(state, ground.blocks, next) -> return endAgainst(next)
                }
                at = next
            }
            close(at, HALF)
        }
    }

    /**
     * The ways a laser travelling [travelling] leaves a rime crystal of [state]: every way but back and into the block
     * it grows from.
     */
    private fun refractedOutOf(state: BlockState, travelling: Direction): List<Direction> {
        val intoItsBase = state.getValue(BlockStateProperties.FACING).opposite
        return Direction.entries.filter { it != travelling.opposite && it != intoItsBase }
    }

    /** Whether [entity] stands in a beam's way: anything solid that moves, but never a spectator or whoever is light too. */
    fun stopsBeams(entity: Entity): Boolean {
        if (LightPulse.isLight(entity)) return false
        val isSolid = entity is LivingEntity || entity is VehicleEntity
        return isSolid && entity.isAlive && EntitySelector.NO_SPECTATORS.test(entity)
    }

    /** How far from [start] toward [end] the line enters [box], none at all where it starts inside, or null if it misses. */
    fun distanceInto(box: AABB, start: Vec3, end: Vec3): Double? =
        if (box.contains(start)) 0.0 else box.clip(start, end).map { it.distanceTo(start) }.orElse(null)

    /** Whether light goes on through [state]: what has no collision and glass, but never tinted glass. */
    fun passes(state: BlockState, level: BlockGetter, pos: BlockPos): Boolean {
        if (state.`is`(STOPS_BEAMS)) return false
        return state.`is`(LETS_BEAMS_THROUGH) || state.getCollisionShape(level, pos).isEmpty
    }
}

/**
 * The beams reaching a block, each from its own source and direction (one beam split and brought back together arrives
 * twice), and each lasting until its time runs out.
 */
class IncomingBeams {
    private data class Arrival(val light: Light, val diffuse: Boolean, val until: Long)

    private val arriving = mutableMapOf<Pair<BlockPos, Direction>, Arrival>()

    fun take(source: BlockPos, travelling: Direction, light: Light, diffuse: Boolean, until: Long) {
        arriving[source to travelling] = Arrival(light, diffuse, until)
    }

    /**
     * All the light still arriving at [now], added together, or null where none is, leaving out any beam already focused
     * by one of [refusing].
     */
    fun lightAt(now: Long, refusing: Set<BlockPos> = emptySet()): Light? {
        forgetPast(now)
        val taken = arriving.values.map { it.light }.filterNot { it.wasFocusedByAnyOf(refusing) }
        return Light.together(taken)
    }

    /** Whether every beam still arriving at [now] is unfocused. */
    fun isAllDiffuseAt(now: Long): Boolean {
        forgetPast(now)
        return arriving.values.all { it.diffuse }
    }

    private fun forgetPast(now: Long) {
        arriving.values.removeIf { it.until < now }
    }
}
