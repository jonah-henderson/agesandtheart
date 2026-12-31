package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.ride.CarOnTrack
import co.voik.agesandtheart.locomotion.track.AnchorTurn
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Leaving
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import co.voik.agesandtheart.locomotion.track.WideEdges
import com.mojang.serialization.Codec
import io.netty.buffer.ByteBuf
import net.minecraft.core.BlockPos
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.util.StringRepresentable
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.phys.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sqrt

/** How a click lays track: through its anchors smoothly, or only straight and in quarter turns, wide or tight. */
enum class LayingMode(private val key: String) : StringRepresentable {
    SMOOTH("smooth"),
    STRAIGHT_WIDE("straight_wide"),
    STRAIGHT_TIGHT("straight_tight"),
    ;

    override fun getSerializedName(): String = key

    val isStraight: Boolean get() = this != SMOOTH

    val next: LayingMode get() = entries[(ordinal + 1) % entries.size]

    companion object {
        val CODEC: Codec<LayingMode> = StringRepresentable.fromEnum { entries.toTypedArray() }
        val STREAM_CODEC: StreamCodec<ByteBuf, LayingMode> = ByteBufCodecs.idMapper({ entries[it] }, LayingMode::ordinal)
    }
}

/**
 * Track laid straight, for building on flat ground: from the anchor laid from, along the nearest of the eight headings it
 * leaves by, on to the place looked at, turning at most once and by a quarter turn that enters and leaves straight. A wide
 * course turns as widely as the place allows; a tight one runs straight as far as it can and turns at the smallest corner
 * that rides. It ends across the way it set off, or along it where the anchor it ends at is turned nearer that way
 * ([endsAlong]): then it goes across first and turns back. A place higher or lower is climbed to evenly over the course, which ends level and headed along it again. Wide
 * track running square keeps to the edge of the blocks on one side of the way it goes, its right where the anchor laid from
 * leaves it free to choose.
 */
object StraightCourses {

    /** An anchor a course passes through or ends at, the way its track leaves it onward, and how it is turned. */
    data class Stop(val at: BlockPos, val heading: Vec3, val turn: AnchorTurn)

    /**
     * What laying a straight course would do: the anchor laid from turned level along it where it had no track, [startTurn];
     * each leg laid as [LayingPreview] says, one to each stop in turn, the last ending the course; or why it cannot be laid
     * at all.
     */
    class Course(val startTurn: AnchorTurn?, val stops: List<Stop>, val legs: List<LayingPreview>, val planProblem: String?) {
        val end: BlockPos? get() = stops.lastOrNull()?.at

        /** The anchors the course passes through on its way, whose aims are left to their neighbours. */
        val onTheWay: Set<BlockPos> get() = stops.dropLast(1).mapTo(HashSet()) { it.at }

        /** How many spans it lays, each a track item. */
        val spansLaid: Int get() = legs.sumOf { it.spansLaid }

        /** Why it cannot be laid, as a message's key; null where it can. */
        val problem: String? get() = planProblem ?: legs.firstNotNullOfOrNull { it.problem }

        /** The course as one preview from [from], toward [target] where it has no stops: every span it lays, and the anchors on its way. */
        fun asPreview(from: BlockPos, target: BlockPos, network: TrackNetwork): LayingPreview = LayingPreview(
            from = from,
            to = end ?: target,
            network = legs.lastOrNull()?.network ?: network,
            refusal = legs.firstNotNullOfOrNull { it.refusal },
            spans = legs.flatMap { it.spans }.asReversed().distinctBy { it.link }.asReversed(),
            alsoPlaced = legs.flatMap { it.alsoPlaced } + stops.dropLast(1).map { it.at },
            courseProblem = planProblem ?: legs.firstNotNullOfOrNull { it.courseProblem },
        )
    }

    /**
     * The straight course from [from] toward [target] on [network], wide or tight as [mode] says. The anchor it ends at is
     * turned as [nextTurn] says but headed along the course and level, across the way it set off or along it, whichever is
     * nearer the yaw [nextTurn] has; those on its way are headed along it, rolled as
     * [nextTurn] says and raised to the height the climb has reached there.
     */
    fun of(
        network: TrackNetwork,
        from: BlockPos,
        target: BlockPos,
        gauge: Gauge,
        mode: LayingMode,
        nextTurn: AnchorTurn,
        level: BlockGetter,
        car: CarOnTrack?,
        leaving: Leaving,
    ): Course {
        val outward = network.outwardLeaving(from, Vec3.atCenterOf(target), leaving)
        val heading = TrackNetwork.headingOf(TrackNetwork.nearestHeadingIndex(outward))
        val setsOff = Step(heading.x.roundToInt(), heading.z.roundToInt())
        val offset = Step(target.x - from.x, target.z - from.z)
        val facing = Way.toward(offset, setsOff)
        if (facing.along <= 0) return Course(null, emptyList(), emptyList(), "straight_not_ahead")
        val isLone = network.linksAt(from).isEmpty()
        val endsAlong = facing.aside != 0 && endsAlong(nextTurn, setsOff)
        // With no track at the anchor laid from, the course may set off the other way instead.
        val way = if (endsAlong && isLone) Way.toward(offset, facing.across.times(facing.aside.sign)) else facing
        val (ahead, across, along, aside) = way
        val fromTurn = network.turnOf(from)
        val levelled = if (isLone) levelAlong(fromTurn, ahead.heading) else null
        val isSquare = ahead.x == 0 || ahead.z == 0
        val isFreeToMoveSideways = isLone && fromTurn.east == null && fromTurn.south == null
        val standsToTheRight = when {
            !gauge.runsAlongAnEdge || !isSquare -> null
            isFreeToMoveSideways -> WideEdges.HALF_A_BLOCK
            else -> fromTurn.offset.dot(across.heading)
        }
        val startTurn = if (standsToTheRight != null && isFreeToMoveSideways) {
            WideEdges.movedAcross(levelled ?: fromTurn, across.heading, standsToTheRight)
        } else {
            levelled
        }
        val start = startTurn?.let { network.withTurn(from, it) } ?: network
        val climb = target.y - from.y
        val turnsBack = endsAlong && !isLone && min(along, abs(aside)) >= 2
        fun courseTurning(radius: Int): Course {
            val stops = stopsOf(from, Plan(way, radius, climb, turnsBack), nextTurn, standsToTheRight)
            return laid(start, startTurn, from, stops, gauge, level, car, leaving)
        }
        if (aside == 0) return courseTurning(0)
        val widest = min(along, abs(aside)) / (if (turnsBack) 2 else 1)
        if (mode == LayingMode.STRAIGHT_WIDE) return courseTurning(widest)
        return (1..widest).asSequence().map(::courseTurning).firstOrNull { it.problem == null } ?: courseTurning(widest)
    }

    /** Whether [turn]'s yaw is nearer the way [setsOff] runs, either way along it, than square across it; not where it has none. */
    private fun endsAlong(turn: AnchorTurn, setsOff: Step): Boolean {
        val heading = turn.headingIfTurned ?: return false
        return abs(heading.dot(setsOff.heading)) > HALFWAY_ROUND
    }

    /** A step across the grid, in whole blocks east and south. */
    private data class Step(val x: Int, val z: Int) {
        fun dot(other: Step): Int = x * other.x + z * other.z
        fun times(by: Int): Step = Step(x * by, z * by)
        operator fun plus(other: Step): Step = Step(x + other.x, z + other.z)
        val length: Double get() = sqrt(dot(this).toDouble())
        val heading: Vec3 get() = Vec3(x.toDouble(), 0.0, z.toDouble()).normalize()
    }

    /** Going [along] steps [ahead] and [aside] steps [across]. */
    private data class Way(val ahead: Step, val across: Step, val along: Int, val aside: Int) {
        companion object {
            /** The way that covers [offset], as nearly as it can, setting off [ahead]. */
            fun toward(offset: Step, ahead: Step): Way {
                val across = Step(-ahead.z, ahead.x)
                fun stepsOn(axis: Step) = (offset.dot(axis).toDouble() / axis.dot(axis)).roundToInt()
                return Way(ahead, across, stepsOn(ahead), stepsOn(across))
            }
        }
    }

    /**
     * A course going [way], turning once by a quarter turn of [radius] steps, or where it [turnsBack], across at once and then
     * back to the way it set off, by two of them; and [climb] blocks up.
     */
    private data class Plan(val way: Way, val radius: Int, val climb: Int, val turnsBack: Boolean)

    /** Where a stop stands on the grid from the course's start, the way its track leaves it, and how far along the course it is, in blocks. */
    private class Reached(val step: Step, val heading: Vec3, val travelled: Double)

    /**
     * The stops of [plan] from [from]: the end of each turn, and of each straight run there is room for before or after one;
     * each raised as far up the climb as it is along the course, and its track moved
     * [standsToTheRight] blocks to the right of the way it goes, where that is given.
     */
    private fun stopsOf(from: BlockPos, plan: Plan, nextTurn: AnchorTurn, standsToTheRight: Double?): List<Stop> {
        val reached = reachedOf(plan)
        val whole = reached.last().travelled
        return reached.mapIndexed { index, stop ->
            val isTheEnd = index == reached.lastIndex
            val height = if (isTheEnd || whole <= 0) plan.climb.toDouble() else plan.climb * stop.travelled / whole
            val cell = height.roundToInt()
            val at = BlockPos(from.x + stop.step.x, from.y + cell, from.z + stop.step.z)
            val turn = if (isTheEnd) levelAlong(nextTurn, stop.heading) else onTheWayAlong(nextTurn, stop.heading, height - cell)
            val toTheRight = Vec3(-stop.heading.z, 0.0, stop.heading.x)
            Stop(at, stop.heading, standsToTheRight?.let { WideEdges.movedAcross(turn, toTheRight, it) } ?: turn)
        }
    }

    private fun reachedOf(plan: Plan): List<Reached> {
        val (ahead, across, along, aside) = plan.way
        val turned = across.times(aside.sign)
        val radius = plan.radius
        val reached = mutableListOf<Reached>()
        var step = Step(0, 0)
        var travelled = 0.0
        fun runOn(way: Step, steps: Int) {
            if (steps <= 0) return
            step += way.times(steps)
            travelled += steps * way.length
            reached += Reached(step, way.heading, travelled)
        }
        fun turnTo(way: Step, leaving: Step) {
            step += leaving.times(radius) + way.times(radius)
            travelled += PI / 2 * radius * way.length
            reached += Reached(step, way.heading, travelled)
        }
        if (radius == 0) {
            runOn(ahead, along)
        } else if (plan.turnsBack) {
            turnTo(turned, leaving = ahead)
            runOn(turned, abs(aside) - 2 * radius)
            turnTo(ahead, leaving = turned)
            runOn(ahead, along - 2 * radius)
        } else {
            runOn(ahead, along - radius)
            turnTo(turned, leaving = ahead)
            runOn(turned, abs(aside) - radius)
        }
        return reached
    }

    /** Each span of a course through [stops] previewed in turn, each on the network the one before it would leave. */
    private fun laid(
        network: TrackNetwork,
        startTurn: AnchorTurn?,
        from: BlockPos,
        stops: List<Stop>,
        gauge: Gauge,
        level: BlockGetter,
        car: CarOnTrack?,
        leaving: Leaving,
    ): Course {
        val onTheWay = stops.dropLast(1).mapTo(HashSet()) { it.at }
        /** Whether [stop] cannot be had: an anchor must be placed on the way, and one placed at the end where none is yet. */
        fun isBlocked(stop: Stop): Boolean {
            val isAnAnchor = stop.at in network.anchors
            val canBePlaced = level.getBlockState(stop.at).canBeReplaced()
            return if (stop.at in onTheWay) isAnAnchor || !canBePlaced else !isAnAnchor && !canBePlaced
        }
        if (stops.any(::isBlocked)) return Course(startTurn, stops, emptyList(), "cannot_place")
        val legs = stops.indices.fold(emptyList<LayingPreview>()) { laidSoFar, index ->
            val stop = stops[index]
            val reached = laidSoFar.lastOrNull()?.network ?: network
            val start = if (index == 0) from else stops[index - 1].at
            val leavingHere = if (index == 0) leaving else Leaving.FREE_SIDE
            laidSoFar + LayingPreview.of(reached, start, stop.at, gauge, stop.turn, level, car, leavingHere, lettingGoOf = onTheWay)
        }
        return Course(startTurn, stops, legs, null)
    }

    /** [turn] headed along [heading] and level, its roll and where it holds its track kept. */
    private fun levelAlong(turn: AnchorTurn, heading: Vec3): AnchorTurn = headedAlong(turn.copy(pitch = 0), heading)

    /**
     * [turn] headed along [heading], its pitch left to its neighbours so it lies along the climb, its roll kept and its track
     * held [raisedBy] blocks up, to the nearest sixteenth.
     */
    private fun onTheWayAlong(turn: AnchorTurn, heading: Vec3, raisedBy: Double): AnchorTurn {
        val raised = (raisedBy * SIXTEENTHS).roundToInt().takeIf { it != 0 }
        return headedAlong(AnchorTurn(roll = turn.roll, up = raised), heading)
    }

    private fun headedAlong(turn: AnchorTurn, heading: Vec3): AnchorTurn =
        turn.copy(yaw = null).facing(atan2(-heading.x, heading.z) * DEGREES, EIGHTH_OF_A_TURN)

    private const val DEGREES = 180 / PI
    private const val EIGHTH_OF_A_TURN = 45.0
    private const val SIXTEENTHS = 16.0

    /** The cosine of an eighth of a turn, and a little more so that halfway counts as across. */
    private const val HALFWAY_ROUND = 0.7072
}
