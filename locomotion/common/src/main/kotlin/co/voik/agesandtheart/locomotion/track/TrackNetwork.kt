package co.voik.agesandtheart.locomotion.track

import co.voik.agesandtheart.locomotion.ball.BallRolling
import co.voik.agesandtheart.locomotion.ball.SpinnerHoops
import com.mojang.serialization.Codec
import com.mojang.serialization.MapCodec
import com.mojang.serialization.codecs.RecordCodecBuilder
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.util.Mth
import net.minecraft.util.StringRepresentable
import net.minecraft.world.level.block.Block
import net.minecraft.world.phys.Vec3
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap

/** The two ways track leaves an anchor: along the way the anchor is aimed, and against it. */
enum class Side(private val key: String) : StringRepresentable {
    FRONT("front"),
    BACK("back"),
    ;

    val opposite: Side get() = if (this == FRONT) BACK else FRONT

    override fun getSerializedName(): String = key

    companion object {
        val CODEC: Codec<Side> = StringRepresentable.fromEnum(Side::values)
    }
}

/** Which side of the anchor it is laid from a new span leaves by. */
enum class Leaving {
    /** The side facing the anchor across the span, as a course is laid. */
    TOWARD,

    /** The side no span leaves by yet, however far the span curves back; where both sides or neither have spans, the side facing. */
    FREE_SIDE,

    /** The side across from [FREE_SIDE]'s. */
    OTHER_SIDE,
}

/** One side of one anchor, where spans meet it. */
data class End(val anchor: BlockPos, val side: Side) {
    companion object {
        val CODEC: Codec<End> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.fieldOf("anchor").forGetter(End::anchor),
                Side.CODEC.fieldOf("side").forGetter(End::side),
            ).apply(instance, ::End)
        }
    }
}

/** A span laid from one end to another, its rails at [gauge]. */
data class Link(val from: End, val to: End, val gauge: Gauge) {

    fun touches(anchor: BlockPos): Boolean = from.anchor == anchor || to.anchor == anchor

    /** The two anchors it runs between, whichever way it was laid: what its look is kept under. */
    val spanned: Set<BlockPos> get() = setOf(from.anchor, to.anchor)

    /** This span's end at [anchor]. */
    fun endAt(anchor: BlockPos): End = if (from.anchor == anchor) from else to

    /** The end across the span from [anchor]. */
    fun endAcrossFrom(anchor: BlockPos): End = if (from.anchor == anchor) to else from

    companion object {
        val CODEC: Codec<Link> = RecordCodecBuilder.create { instance ->
            instance.group(
                End.CODEC.fieldOf("from").forGetter(Link::from),
                End.CODEC.fieldOf("to").forGetter(Link::to),
                Gauge.CODEC.optionalFieldOf("gauge").forGetter { Optional.of(it.gauge) },
                Mounting.BEFORE_GAUGES.optionalFieldOf("style").forGetter { Optional.empty() },
            ).apply(instance) { from, to, gauge, before -> Link(from, to, gauge.or { before.map(Mounting::gauge) }.orElse(Gauge.NARROW)) }
        }
    }
}

/**
 * A short way across from the end of one run of track to the end of another, built some other way, which a car crosses at
 * a stop, changing how it is held. It leaves each anchor through the side no span leaves it by.
 */
data class Transfer(val from: End, val to: End) {

    fun touches(anchor: BlockPos): Boolean = from.anchor == anchor || to.anchor == anchor

    /** The anchor across the transfer from [anchor]. */
    fun anchorAcrossFrom(anchor: BlockPos): BlockPos = if (from.anchor == anchor) to.anchor else from.anchor

    companion object {
        val CODEC: Codec<Transfer> = RecordCodecBuilder.create { instance ->
            instance.group(
                End.CODEC.fieldOf("from").forGetter(Transfer::from),
                End.CODEC.fieldOf("to").forGetter(Transfer::to),
            ).apply(instance, ::Transfer)
        }
    }
}

/** Why two anchors could not be linked, or joined by a transfer. */
enum class LinkRefusal(val key: String) {
    NOT_AN_ANCHOR("not_an_anchor"),
    SAME_ANCHOR("same_anchor"),
    ALREADY_LINKED("already_linked"),
    TOO_FAR("too_far"),
    SIDE_FULL("side_full"),
    TURNTABLE_DECK("turntable_deck"),
    NOT_A_TRACK_END("not_a_track_end"),
    TRANSFER_TOO_FAR("transfer_too_far"),
    TRANSFER_ON_GRAVITY_TRACK("transfer_on_gravity_track"),
    GRAVITY_TRACK_BRANCHING("gravity_track_branching"),
    SWITCH_TAKES_ONLY_GRAVITY_TRACK("switch_takes_only_gravity_track"),
    SPINNER_TAKES_TRACK_ABOUT_IT("spinner_takes_track_about_it"),
    SWITCH_TAKES_TRACK_AT_ITS_ENDS("switch_takes_track_at_its_ends"),
    GRAVITY_TRACK_MEETS_CAR_TRACK("gravity_track_meets_car_track"),
}

/** Why a turntable could not be placed over an anchor. */
enum class TurntableRefusal(val key: String) {
    NOT_A_STRAIGHT_END("turntable_not_straight"),
    SIDES_DIFFER("turntable_sides_differ"),
    ON_GRAVITY_TRACK("turntable_on_gravity_track"),
}

/** The parts of a turntable each drawn in a block's texture of the player's choosing. */
enum class TurntablePart { PLATFORM, PIN, RING }

/**
 * A turntable over the anchor it pivots about: its deck runs [reach] each way from there, with rails at [gauge], and lies
 * along [heading], one of the eight level headings ([TrackNetwork.headingOf]) or the one opposite, as it last turned. Its
 * platform, its pin (the post it turns on) and its ring rail are drawn in the textures of [platform], [pin] and [ring], or
 * planks and iron where none was given. One [isSuspended] is carried from above.
 */
data class Turntable(
    val reach: Double,
    val gauge: Gauge,
    val heading: Int,
    val platform: Block? = null,
    val isSuspended: Boolean = false,
    val pin: Block? = null,
    val ring: Block? = null,
) {
    fun lookOf(part: TurntablePart): Block? = when (part) {
        TurntablePart.PLATFORM -> platform
        TurntablePart.PIN -> pin
        TurntablePart.RING -> ring
    }

    fun withLook(part: TurntablePart, block: Block?): Turntable = when (part) {
        TurntablePart.PLATFORM -> copy(platform = block)
        TurntablePart.PIN -> copy(pin = block)
        TurntablePart.RING -> copy(ring = block)
    }

    /** Whether it carries a car held as [hold]: standing cars from below, hanging ones from above, and none held beside. */
    fun carries(hold: Hold): Boolean = when (hold) {
        Hold.STANDING -> !isSuspended
        Hold.HANGING -> isSuspended
        Hold.BESIDE -> false
    }

    companion object {
        val CODEC: Codec<Turntable> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.DOUBLE.fieldOf("reach").forGetter(Turntable::reach),
                Gauge.CODEC.fieldOf("gauge").forGetter(Turntable::gauge),
                Codec.INT.fieldOf("heading").forGetter(Turntable::heading),
                BuiltInRegistries.BLOCK.byNameCodec().lenientOptionalFieldOf("platform").forGetter { Optional.ofNullable(it.platform) },
                Codec.BOOL.optionalFieldOf("suspended", false).forGetter(Turntable::isSuspended),
                BuiltInRegistries.BLOCK.byNameCodec().lenientOptionalFieldOf("pin").forGetter { Optional.ofNullable(it.pin) },
                BuiltInRegistries.BLOCK.byNameCodec().lenientOptionalFieldOf("ring").forGetter { Optional.ofNullable(it.ring) },
            ).apply(instance) { reach, gauge, heading, platform, isSuspended, pin, ring ->
                Turntable(reach, gauge, heading, platform.orElse(null), isSuspended, pin.orElse(null), ring.orElse(null))
            }
        }
    }
}

/**
 * A run of track with no junction in it, its anchors in the order it runs through them, all of its rails at [gauge]: the
 * track a car can ride until there are junctions to choose at.
 */
data class Chain(val anchors: List<BlockPos>, val gauge: Gauge) {

    /** This chain run so that it begins at [anchor], or null where [anchor] is not one of its ends. */
    fun startingAt(anchor: BlockPos): Chain? = when (anchor) {
        anchors.first() -> this
        anchors.last() -> copy(anchors = anchors.reversed())
        else -> null
    }

    /** Whether this chain and [route] share a span. */
    fun sharesASpanWith(route: List<BlockPos>): Boolean =
        route.zipWithNext().any { (from, to) -> from in anchors && to in anchors }

    /** This chain run the way [route] ran, where the two share a span; as it is otherwise. */
    fun orientedLike(route: List<BlockPos>): Chain {
        val sharedSpan = route.zipWithNext().firstOrNull { (from, to) -> from in anchors && to in anchors } ?: return this
        val runsBackward = anchors.indexOf(sharedSpan.first) > anchors.indexOf(sharedSpan.second)
        return if (runsBackward) copy(anchors = anchors.reversed()) else this
    }
}

/**
 * The track in a level: its anchors, the spans laid between their sides, how players have turned the anchors, and the aims
 * held by anchors that had track when more was laid from them, so that laying never reshapes track already laid. Any other
 * anchor aims itself along its spans on every axis a player has not turned: from the spans behind it toward the spans ahead,
 * or, at the end of a span from an anchor holding its aim, on round the arc that span begins. Every dock is among its
 * [stops], and every turntable among its [turntables], under the anchor it pivots about: the deck's halves are spans from
 * there to an anchor at each end it has track at, its spokes, each straight out toward its own heading
 * ([headingFromTurntable]). Its [holdingDocks] are where a car may wait for its way to clear, and are no stops.
 */
class TrackNetwork(
    val anchors: Set<BlockPos>,
    val links: List<Link>,
    val turns: Map<BlockPos, AnchorTurn> = emptyMap(),
    val transfers: List<Transfer> = emptyList(),
    val stops: Map<BlockPos, StopSettings> = emptyMap(),
    val heldAims: Map<BlockPos, Vec3> = emptyMap(),
    val turntables: Map<BlockPos, Turntable> = emptyMap(),
    val holdingDocks: Set<BlockPos> = emptySet(),
    val orientationBoundaries: Map<BlockPos, Side> = emptyMap(),
    val spanLooks: Map<Set<BlockPos>, Block> = emptyMap(),
    val supports: Map<BlockPos, RailSupport> = emptyMap(),
    val dismountStations: Set<BlockPos> = emptySet(),
    val switches: Map<BlockPos, SwitchSetting> = emptyMap(),
    val boosters: Map<BlockPos, Booster> = emptyMap(),
    val detectors: Map<BlockPos, Set<BlockPos>> = emptyMap(),
    val spinners: Map<BlockPos, Spinner> = emptyMap(),
    val oneWays: Map<Set<BlockPos>, BlockPos> = emptyMap(),
    val catchCones: Set<BlockPos> = emptySet(),
) {
    /** A span's look is let go of with the span, and a support with the span it grips, or where the span no longer passes it. */
    private fun with(
        anchors: Set<BlockPos> = this.anchors,
        links: List<Link> = this.links,
        turns: Map<BlockPos, AnchorTurn> = this.turns,
        transfers: List<Transfer> = this.transfers,
        stops: Map<BlockPos, StopSettings> = this.stops,
        heldAims: Map<BlockPos, Vec3> = this.heldAims,
        turntables: Map<BlockPos, Turntable> = this.turntables,
        holdingDocks: Set<BlockPos> = this.holdingDocks,
        orientationBoundaries: Map<BlockPos, Side> = this.orientationBoundaries,
        spanLooks: Map<Set<BlockPos>, Block> = this.spanLooks,
        supports: Map<BlockPos, RailSupport> = this.supports,
        dismountStations: Set<BlockPos> = this.dismountStations,
        switches: Map<BlockPos, SwitchSetting> = this.switches,
        boosters: Map<BlockPos, Booster> = this.boosters,
        detectors: Map<BlockPos, Set<BlockPos>> = this.detectors,
        spinners: Map<BlockPos, Spinner> = this.spinners,
        oneWays: Map<Set<BlockPos>, BlockPos> = this.oneWays,
        catchCones: Set<BlockPos> = this.catchCones,
    ): TrackNetwork {
        val spannedNow by lazy { links.mapTo(HashSet()) { it.spanned } }
        val stillSpanned = if (links === this.links) spanLooks else spanLooks.filterKeys { it in spannedNow }
        val boostersStillBy = if (links === this.links) boosters else boosters.filterValues { it.spanned in spannedNow }
        val detectorsStillBy = if (links === this.links) detectors else detectors.filterValues { it in spannedNow }
        val oneWaysStillSpanned = if (links === this.links) oneWays else oneWays.filterKeys { it in spannedNow }
        fun changedWith(supports: Map<BlockPos, RailSupport>) =
            TrackNetwork(anchors, links, turns, transfers, stops, heldAims, turntables, holdingDocks, orientationBoundaries, stillSpanned, supports, dismountStations, switches, boostersStillBy, detectorsStillBy, spinners, oneWaysStillSpanned, catchCones)
                .keepingTheTracksOf(this)
        val trackMayHaveMoved = links !== this.links || turns !== this.turns || heldAims !== this.heldAims || anchors !== this.anchors || turntables !== this.turntables
        if (supports.isEmpty() || !trackMayHaveMoved) return changedWith(supports)
        val trackBefore = supports.values.map { it.spanned }.distinct().associateWith { spanned -> linkSpanning(spanned)?.let(::spanTrackOf)?.points }
        val changed = changedWith(supports)
        fun liesAsItDid(spanned: Set<BlockPos>): Boolean {
            val points = changed.linkSpanning(spanned)?.let(changed::spanTrackOf)?.points
            return points != null && points == trackBefore[spanned]
        }
        val unmoved = trackBefore.keys.filterTo(HashSet(), ::liesAsItDid)
        val stillGripped = supports.filter { (cell, support) -> support.spanned in unmoved || changed.supportPlaceOf(cell, support) != null }
        return if (stillGripped.size == supports.size) changed else changedWith(stillGripped)
    }

    /** Each track made for a span here, by the points it runs through, since a track is slow to measure. */
    private val tracksByPoints = ConcurrentHashMap<List<TrackPoint>, Track>()

    /** The tracks made for the network this was changed from, used again for each span that lies as it did. */
    private var tracksBefore: Map<List<TrackPoint>, Track> = emptyMap()

    /** It, using again the tracks made for [before] where its spans lie as they did there. */
    fun keepingTheTracksOf(before: TrackNetwork): TrackNetwork = also {
        tracksBefore = if (before.tracksByPoints.isEmpty()) before.tracksBefore else before.tracksByPoints
    }

    private fun trackThrough(points: List<TrackPoint>): Track = tracksByPoints.computeIfAbsent(points) { tracksBefore[it] ?: Track(it) }

    /** Its track divided into sections between places to wait, found as they are asked for. */
    val sections: TrackSections by lazy { TrackSections(this) }

    private val tracksMade = ConcurrentHashMap<Chain, Track>()
    private val spanTracksMade = ConcurrentHashMap<Link, Track>()
    private val lengthsMade = ConcurrentHashMap<Link, Double>()
    private val stopsInOrderMade = ConcurrentHashMap<BlockPos, List<BlockPos>>()
    private val turntablesTaken = ConcurrentHashMap<BlockPos, Boolean>()

    /** Whether a turntable could be placed over the anchor at [pivot]. */
    fun takesATurntable(pivot: BlockPos): Boolean = turntablesTaken.getOrPut(pivot) { withTurntablePlaced(pivot) is Result.Done }

    /** The stops on the track [from] stands on, numbered from one in the lasting order [Routes.reachedInOrder] gives. */
    fun stopsInOrderFrom(from: BlockPos): List<BlockPos> =
        stopsInOrderMade.getOrPut(from) { Routes.reachedInOrder(this, from).filter { it in stops } }

    private val linksByEnd: Map<End, List<Link>> by lazy {
        links.flatMap { link -> listOf(link.from to link, link.to to link) }.groupBy({ it.first }, { it.second })
    }

    fun linksAt(end: End): List<Link> = linksByEnd[end].orEmpty()

    fun linksAt(anchor: BlockPos): List<Link> = linksAt(End(anchor, Side.FRONT)) + linksAt(End(anchor, Side.BACK))

    /** The spans [anchor] draws: those laid from it. */
    fun linksFrom(anchor: BlockPos): List<Link> = linksAt(anchor).filter { it.from.anchor == anchor }

    fun withAnchor(anchor: BlockPos): TrackNetwork = with(anchors = anchors + anchor)

    fun withoutAnchor(anchor: BlockPos): TrackNetwork = with(
        anchors = anchors - anchor,
        links = links.filterNot { it.touches(anchor) },
        turns = turns - anchor,
        transfers = transfers.filterNot { it.touches(anchor) },
        stops = stops - anchor,
        heldAims = heldAims - anchor,
        turntables = turntables - anchor,
        holdingDocks = holdingDocks - anchor,
        orientationBoundaries = orientationBoundaries - anchor,
        dismountStations = dismountStations - anchor,
        catchCones = catchCones - anchor,
        switches = switches - anchor,
        spinners = (spinners - anchor).mapValues { (_, spinner) ->
            spinner.copy(exits = spinner.exits.filterValues { it != anchor }, entries = spinner.entries.filterValues { it != anchor })
        },
    )

    /**
     * The network without [link]. The track left keeps its shape: every anchor that would aim itself otherwise for want of the
     * span holds the way it was aimed. A transfer left with no track to leave goes too.
     */
    fun withoutSpan(link: Link): TrackNetwork {
        val linksLeft = links - link
        val bare = link.spanned.filter { anchor -> linksLeft.none { it.touches(anchor) } }
        val cut = with(links = linksLeft, transfers = transfers.filterNot { transfer -> bare.any(transfer::touches) })
        return cut.holdingAimsOf(this)
    }

    /** The network with every anchor that aims itself otherwise than it did [before] holding the way it was aimed then. */
    private tailrec fun holdingAimsOf(before: TrackNetwork): TrackNetwork {
        val moved = anchors.filter { anchor ->
            anchor !in heldAims && automaticAimOf(anchor).distanceToSqr(before.automaticAimOf(anchor)) > AIM_MOVED
        }
        if (moved.isEmpty()) return this
        // One held may have the end of track across from it aim round the arc it now begins, so the rest are looked at again.
        return with(heldAims = heldAims + moved.associateWith(before::automaticAimOf)).holdingAimsOf(before)
    }

    /** The side of the anchor at [anchor] on which a car's orientation is locked, where it bounds one; and unlocked on the other. */
    fun orientationBoundaryAt(anchor: BlockPos): Side? = orientationBoundaries[anchor]

    /** The network with the anchor at [anchor] locking a car's orientation on [locksOn], and bounding none where that is null. */
    fun withOrientationBoundary(anchor: BlockPos, locksOn: Side?): TrackNetwork =
        with(orientationBoundaries = if (locksOn == null) orientationBoundaries - anchor else orientationBoundaries + (anchor to locksOn))

    /** The side of the anchor at [anchor] its span at [gauge] to [toward] leaves by, if they are joined. */
    fun sideLeadingTo(anchor: BlockPos, toward: BlockPos, gauge: Gauge): Side? =
        linksAt(anchor).firstOrNull { it.touches(toward) && it.gauge == gauge }?.endAt(anchor)?.side

    fun isAHoldingDock(anchor: BlockPos): Boolean = anchor in holdingDocks

    /** Whether the anchor at [anchor] is a dismount station, where a ball comes to rest and is broken. */
    fun isADismountStation(anchor: BlockPos): Boolean = anchor in dismountStations

    fun withDismountStation(anchor: BlockPos): TrackNetwork = with(dismountStations = dismountStations + anchor)

    /** Whether the anchor at [anchor] is a catch cone, which takes a flying ball onto the one span it has. */
    fun isACatchCone(anchor: BlockPos): Boolean = anchor in catchCones

    fun withCatchCone(anchor: BlockPos): TrackNetwork = with(catchCones = catchCones + anchor)

    fun withoutCatchCone(anchor: BlockPos): TrackNetwork = with(catchCones = catchCones - anchor)

    /** Whether gravity track ends in the open at [anchor], a ball rolling to it flying off: not at a spinner's point. */
    fun isAnOpenGravityEnd(anchor: BlockPos): Boolean =
        linksAt(anchor).singleOrNull()?.gauge?.isGravity == true && !isASpinnerPoint(anchor)

    private fun isASpinnerPoint(anchor: BlockPos): Boolean =
        spinners.values.any { anchor in it.exits.values || anchor in it.entries.values }

    fun withBooster(cell: BlockPos, booster: Booster): TrackNetwork = with(boosters = boosters + (cell to booster))

    fun withoutBooster(cell: BlockPos): TrackNetwork = with(boosters = boosters - cell)

    /** The network with the booster in [cell] powered or not as [isPowered] says, from [time]. */
    fun withBoosterPowered(cell: BlockPos, isPowered: Boolean, time: Long): TrackNetwork {
        val booster = boosters[cell] ?: return this
        if (booster.power.isPowered == isPowered) return this
        return with(boosters = boosters + (cell to booster.copy(power = booster.power.switchedAt(time))))
    }

    /** The network with each booster in [percents] set to its percentage there, from [time]. */
    fun withBoosterStrengths(percents: Map<BlockPos, Int>, time: Long): TrackNetwork {
        val changed = percents.mapNotNull { (cell, percent) ->
            val booster = boosters[cell]?.takeIf { it.strength.percent != percent } ?: return@mapNotNull null
            cell to booster.copy(strength = booster.strength.setTo(percent, time))
        }
        return if (changed.isEmpty()) this else with(boosters = boosters + changed)
    }

    /** The cells of all the boosters connected to the one in [cell], its own among them: each beside the next, on one span or two that meet. */
    fun boostersConnectedTo(cell: BlockPos): Set<BlockPos> {
        if (cell !in boosters) return emptySet()
        val connected = mutableSetOf(cell)
        val toLookFrom = ArrayDeque(listOf(cell))
        while (toLookFrom.isNotEmpty()) {
            val from = toLookFrom.removeFirst()
            val spanned = boosters.getValue(from).spanned
            for (beside in BlockPos.betweenClosed(from.offset(-1, -1, -1), from.offset(1, 1, 1))) {
                val meetsItsTrack = boosters[beside]?.spanned?.any { it in spanned } == true
                if (meetsItsTrack && beside !in connected) beside.immutable().let { connected += it; toLookFrom += it }
            }
        }
        return connected
    }

    fun spinnerAt(anchor: BlockPos): Spinner? = spinners[anchor]

    fun withSpinner(anchor: BlockPos): TrackNetwork = with(spinners = spinners + (anchor to Spinner()))

    fun withoutSpinner(anchor: BlockPos): TrackNetwork = with(spinners = spinners - anchor)

    /** Where the spinner at [pivot] throws a ball toward [heading]: where an exit's track there begins. */
    fun spinnerExitAt(pivot: BlockPos, heading: Int): Vec3 = pointOf(pivot).add(spinnerHeadingOf(heading).scale(SPINNER_REACH))

    /** The headings about the spinner at [pivot] with neither exit nor entry yet: where track may be begun for it to throw onto. */
    fun freeSpinnerExitsOf(pivot: BlockPos): List<Int> {
        val spinner = spinnerAt(pivot) ?: return emptyList()
        return (0..<SPINNER_HEADINGS).filter { it !in spinner.exits && it !in spinner.entries }
    }

    /** The headings about the spinner at [pivot] where track may end for it to catch a ball: the same as its free exits. */
    fun freeSpinnerEntriesOf(pivot: BlockPos): List<Int> = freeSpinnerExitsOf(pivot)

    /**
     * Where track is attached to the spinner at [pivot] toward [heading] at [point]: beneath or over the hoop facing it,
     * where a ball's middle comes in or goes out straight up or down through it; or out where it throws a ball to.
     */
    fun spinnerPointAt(pivot: BlockPos, heading: Int, point: SpinnerPoint): Vec3 = when (point) {
        SpinnerPoint.OUTER -> spinnerExitAt(pivot, heading)
        SpinnerPoint.BELOW -> spinnerHoopAt(pivot, spinnerHeadingAngleOf(heading)).subtract(0.0, SPINNER_GAP_BENEATH, 0.0)
        SpinnerPoint.ABOVE -> spinnerHoopAt(pivot, spinnerHeadingAngleOf(heading)).add(0.0, SPINNER_GAP_OVER, 0.0)
    }

    /** The way track attached to the spinner at [pivot] toward [heading] at [point] runs there, away from the spinner. */
    fun spinnerPointAway(pivot: BlockPos, heading: Int, point: SpinnerPoint): Vec3 = when (point) {
        SpinnerPoint.BELOW -> UPRIGHT.reverse()
        SpinnerPoint.ABOVE -> UPRIGHT
        SpinnerPoint.OUTER -> thrownLandingWay(pivot, heading)
    }

    /** The way a ball the spinner at [pivot] throws toward [heading] is flying as it comes down on track at its outer point. */
    private fun thrownLandingWay(pivot: BlockPos, heading: Int): Vec3 {
        val hub = spinnerHoopAt(pivot, spinnerHeadingAngleOf(heading))
        val out = spinnerHeadingOf(heading)
        val at = spinnerExitAt(pivot, heading)
        return (0..<LANDING_WAY_REFINED).fold(out) { away, _ ->
            val upFromTheTrack = out.scale(-away.y).add(UPRIGHT.scale(Vec3(away.x, 0.0, away.z).length()))
            val middle = at.add(upFromTheTrack.scale(Gauge.BALL_DIAMETER / 2))
            BallRolling.thrownVelocity(hub, middle).let { BallRolling.landingVelocity(it) }.normalize()
        }
    }

    /**
     * The network with the anchor at [anchor], new and with no spans, attached to the spinner at [pivot] toward [heading] at
     * [point]: held there and aimed away from the spinner. Beneath the hoop it catches a ball, out from it the spinner throws
     * one to it, and over the hoop both.
     */
    fun withSpinnerPoint(pivot: BlockPos, heading: Int, point: SpinnerPoint, anchor: BlockPos): TrackNetwork {
        val spinner = spinnerAt(pivot) ?: return this
        val turn = turnOf(anchor).movedTo(spinnerPointAt(pivot, heading, point).subtract(centreOf(anchor)))
        val catches = point != SpinnerPoint.OUTER
        val throwsTo = point != SpinnerPoint.BELOW
        val attached = spinner.copy(
            exits = if (throwsTo) spinner.exits + (heading to anchor) else spinner.exits,
            entries = if (catches) spinner.entries + (heading to anchor) else spinner.entries,
        )
        return withAnchor(anchor).withTurn(anchor, turn).with(
            heldAims = heldAims + (anchor to spinnerPointAway(pivot, heading, point)),
            spinners = spinners + (pivot to attached),
        )
    }

    /**
     * Whether laying track to [anchor] ends there, laying on from it no further: a spinner's point or the end of a switch's
     * section or a catch cone, which take only the one span, or a dismount station, where the line ends.
     */
    fun endsLayingAt(anchor: BlockPos): Boolean {
        val isASwitchEnd = linksAt(anchor).any { it.endAcrossFrom(anchor).anchor in switches }
        return isASwitchEnd || isASpinnerPoint(anchor) || anchor in dismountStations || anchor in catchCones
    }

    /** The network with [anchors] that are a spinner's points beneath or over its hoops moved so a ball on their track has its middle straight through the hoop. */
    private fun centredOnTheirHoops(anchors: Collection<BlockPos>): TrackNetwork = anchors.fold(this) { network, anchor ->
        (0..<CENTRED_REFINED).fold(network) { refined, _ -> refined.centredOnItsHoop(anchor) }
    }

    private fun centredOnItsHoop(anchor: BlockPos): TrackNetwork {
        val (pivot, heading) = spinnerEntryOf(anchor) ?: return this
        val held = heldAims[anchor] ?: return this
        val isUpright = abs(held.y) > UPRIGHT_ENOUGH
        if (!isUpright) return this
        val link = linksAt(anchor).firstOrNull { it.gauge.isGravity } ?: return this
        val faced = facedForItsBend(anchor, link, held.normalize())
        val track = faced.spanTrackOf(link)
        val along = if (link.from.anchor == anchor) 0.0 else track.length
        val upFromTheTrack = BallRolling.upAt(track, along)
        val middle = spinnerPointAt(pivot, heading, if (held.y > 0) SpinnerPoint.ABOVE else SpinnerPoint.BELOW)
        val trackAt = middle.subtract(upFromTheTrack.scale(Gauge.BALL_DIAMETER / 2))
        return faced.withTurn(anchor, faced.turnOf(anchor).movedTo(trackAt.subtract(centreOf(anchor))))
    }

    /** Whether [anchor] is a spinner's point beneath or over a hoop, whose track is upright there and framed from it. */
    private fun isAnUprightSpinnerPoint(anchor: BlockPos): Boolean {
        val isUpright = heldAims[anchor]?.let { abs(it.y) > UPRIGHT_ENOUGH } == true
        return isUpright && spinnerEntryOf(anchor) != null
    }

    /**
     * The network with [anchor], a spinner's upright point whose track runs [away] from the hoop, turned so a ball on [link]
     * rides the inside of the bend the track makes leaving the hoop, and the track its outside, as round a loop. Its run of
     * track begins there, so which way it is turned to head says which side of the track is up all along it.
     */
    private fun facedForItsBend(anchor: BlockPos, link: Link, away: Vec3): TrackNetwork {
        val track = spanTrackOf(link)
        val startsHere = link.from.anchor == anchor
        val sampledAt = minOf(track.length / 2, BEND_SAMPLED_AT)
        val leaving = track.towardAt(if (startsHere) sampledAt else track.length - sampledAt).scale(if (startsHere) 1.0 else -1.0)
        val bendsToward = Vec3(leaving.x, 0.0, leaving.z)
        if (bendsToward.lengthSqr() < BEND_TOO_SLIGHT) return this
        val rightThere = away.cross(bendsToward.normalize())
        val heading = Vec3(rightThere.z, 0.0, -rightThere.x)
        val yawSteps = (Math.toDegrees(atan2(-heading.x, heading.z)) / Axis.YAW.stepDegrees).roundToInt()
        return withTurn(anchor, turnOf(anchor).copy(yaw = yawSteps))
    }

    /** Where the middle of the hoop facing [angle] stands about the spinner at [pivot], the spider turned so a hoop faces it. */
    fun spinnerHoopAt(pivot: BlockPos, angle: Double): Vec3 =
        pointOf(pivot).add(cos(angle) * SPINNER_HOOP_REACH, Gauge.BALL_DIAMETER / 2, sin(angle) * SPINNER_HOOP_REACH)

    /** The spinner [anchor] is an entry of, and the heading it is at; null where it is none's. */
    fun spinnerEntryOf(anchor: BlockPos): Pair<BlockPos, Int>? = spinners.firstNotNullOfOrNull { (pivot, spinner) ->
        spinner.entries.entries.firstOrNull { it.value == anchor }?.let { pivot to it.key }
    }

    /**
     * The network with the anchor at [anchor], new and with no spans, begun as the spinner at [pivot]'s exit toward [heading]:
     * held where the spinner throws, its aim straight out.
     */
    fun withSpinnerExit(pivot: BlockPos, heading: Int, anchor: BlockPos): TrackNetwork = withSpinnerPoint(pivot, heading, SpinnerPoint.OUTER, anchor)

    /** The gravity span leaving the spinner at [pivot]'s exit toward [heading], and whether it starts there; null where it has none. */
    fun spinnerExitSpan(pivot: BlockPos, heading: Int): Pair<Link, Boolean>? {
        val exit = spinnerAt(pivot)?.exits?.get(heading) ?: return null
        val link = linksAt(exit).firstOrNull { it.gauge.isGravity } ?: return null
        return link to (link.from.anchor == exit)
    }

    /** The network with the spinner at [pivot] set as [setting] from [time]. */
    fun withSpinnerSet(pivot: BlockPos, setting: SpinnerSetting, time: Long): TrackNetwork {
        val spinner = spinnerAt(pivot) ?: return this
        if (spinner.setting == setting) return this
        return with(spinners = spinners + (pivot to spinner.setAt(setting, time)))
    }

    /** The exit after the one the spinner at [pivot] is set to, among those with track to throw onto, or among all where none has. */
    fun nextSpinnerExit(pivot: BlockPos): Int {
        val spinner = spinnerAt(pivot) ?: return 0
        val withTrack = (0..<SPINNER_HEADINGS).filter { spinnerExitSpan(pivot, it) != null }
        val candidates = withTrack.ifEmpty { (0..<SPINNER_HEADINGS).toList() }
        return candidates.firstOrNull { it > spinner.setting.exit } ?: candidates.first()
    }

    fun withDetector(cell: BlockPos, spanned: Set<BlockPos>): TrackNetwork = with(detectors = detectors + (cell to spanned))

    fun withoutDetector(cell: BlockPos): TrackNetwork = with(detectors = detectors - cell)

    /** Whether [cell] holds anything set beneath track: a support, a booster or a detector. */
    fun isTakenBeneathTrack(cell: BlockPos): Boolean = cell in supports || cell in boosters || cell in detectors

    /** The stretch of the span between [spanned] that a block in [cell] beneath it works, on the span itself. */
    private fun stretchBeneath(cell: BlockPos, spanned: Set<BlockPos>): Pair<Link, ClosedFloatingPointRange<Double>>? {
        val link = links.firstOrNull { it.spanned == spanned } ?: return null
        val place = RailSupports.placeOf(spanTrackOf(link), link.gauge, cell, SupportGrip.BOTTOM) ?: return null
        return link to (place.along - BENEATH_TRACK_REACH)..(place.along + BENEATH_TRACK_REACH)
    }

    /** The stretch of each span a booster works, by span: half a block either way of where it meets the track. */
    private val boosterStretches: Map<Link, List<BoosterStretch>> by lazy {
        boosters.entries.mapNotNull { (cell, booster) ->
            val (link, stretch) = stretchBeneath(cell, booster.spanned) ?: return@mapNotNull null
            val pushesForward = link.to.anchor == booster.pushesToward
            link to BoosterStretch(cell, booster, stretch.start, stretch.endInclusive, if (pushesForward) 1.0 else -1.0)
        }.groupBy({ it.first }, { it.second })
    }

    private val detectorStretches: Map<Link, List<Pair<BlockPos, ClosedFloatingPointRange<Double>>>> by lazy {
        detectors.entries.mapNotNull { (cell, spanned) ->
            stretchBeneath(cell, spanned)?.let { (link, stretch) -> link to (cell to stretch) }
        }.groupBy({ it.first }, { it.second })
    }

    /** The stretches of [link] its boosters work. */
    fun boosterStretchesOn(link: Link): List<BoosterStretch> = boosterStretches[link].orEmpty()

    /** The cell of each detector watching [link], and the stretch of it watched. */
    fun detectorStretchesOn(link: Link): List<Pair<BlockPos, ClosedFloatingPointRange<Double>>> = detectorStretches[link].orEmpty()

    /** The booster working [link] at [along], if any. */
    fun boosterAt(link: Link, along: Double): BoosterStretch? = boosterStretches[link]?.firstOrNull { along in it.from..it.to }

    /** The cell of the detector watching [link] at [along], if any. */
    fun detectorAt(link: Link, along: Double): BlockPos? = detectorStretches[link]?.firstOrNull { along in it.second }?.first

    /** How the switch at [anchor] is set, where it is one: where gravity track branches, one span on one side and two on the other. */
    fun switchAt(anchor: BlockPos): SwitchSetting? = switches[anchor]

    fun withSwitch(anchor: BlockPos): TrackNetwork = with(switches = switches + (anchor to SwitchSetting()))

    fun withoutSwitch(anchor: BlockPos): TrackNetwork = with(switches = switches - anchor)

    /** The network with the switch at [anchor] thrown over to its other branch at [time]. */
    fun withSwitchThrown(anchor: BlockPos, time: Long): TrackNetwork {
        val setting = switches[anchor] ?: return this
        return with(switches = switches + (anchor to setting.thrownOverAt(time)))
    }

    /** The ways through a switch: its one span in at its back, and its branches out of its front, left and right looking out; each null until laid. */
    data class SwitchWays(val stem: Link?, val left: Link?, val right: Link?) {
        /** The branch a switch set as [isThrown] sends a ball down: the right where thrown, else the left. */
        fun setTo(isThrown: Boolean): Link? = if (isThrown) right else left
    }

    /** Right, looking out of the front of the switch at [anchor], level. */
    fun switchRightLookingOut(anchor: BlockPos): Vec3 {
        val outward = outwardAt(End(anchor, Side.FRONT))
        return outward.cross(UPRIGHT).takeIf { it.lengthSqr() > TOO_SHORT }?.normalize() ?: turnOf(anchor).headingIfTurned?.cross(UPRIGHT) ?: EASTWARD
    }

    /** Where the fixed section of the switch at [anchor] toward [way] ends, where track is attached to it, and the way it runs there, away from the switch. */
    fun switchEndOf(anchor: BlockPos, way: SwitchWay): SwitchEnd {
        val point = pointOf(anchor)
        val aim = outwardAt(End(anchor, Side.FRONT))
        val right = switchRightLookingOut(anchor)
        if (way == SwitchWay.STEM) return SwitchEnd(point.subtract(aim.scale(SWITCH_STEM_REACH)), aim.reverse())
        val sign = if (way == SwitchWay.RIGHT) 1.0 else -1.0
        val at = point.add(aim.scale(SWITCH_BRANCH_ALONG)).add(right.scale(sign * SWITCH_BRANCH_ASIDE))
        val turnedAtItsEnd = 2 * SWITCH_SPLAY
        return SwitchEnd(at, aim.scale(cos(turnedAtItsEnd)).add(right.scale(sign * sin(turnedAtItsEnd))).normalize())
    }

    /** The ways of the switch at [anchor] whose fixed section is not attached yet. */
    fun freeSwitchWaysOf(anchor: BlockPos): List<SwitchWay> {
        if (switches[anchor] == null) return emptyList()
        val ways = switchWaysAt(anchor)
        return listOfNotNull(
            SwitchWay.STEM.takeIf { ways.stem == null },
            SwitchWay.LEFT.takeIf { ways.left == null },
            SwitchWay.RIGHT.takeIf { ways.right == null },
        )
    }

    /**
     * The network with the anchor at [anchor], new and with no spans, attached to the switch at [switch] as the end of its
     * fixed section toward [way], at [gauge]: held where that section ends and aimed along it, the switch holding its aim.
     */
    fun withSwitchEnd(switch: BlockPos, way: SwitchWay, anchor: BlockPos, gauge: Gauge): TrackNetwork {
        if (switches[switch] == null) return this
        val end = switchEndOf(switch, way)
        val turn = turnOf(anchor).movedTo(end.at.subtract(centreOf(anchor)))
        val switchSide = if (way == SwitchWay.STEM) Side.BACK else Side.FRONT
        val section = Link(End(switch, switchSide), End(anchor, Side.BACK), gauge)
        val switchAim = aimOf(switch)
        return withAnchor(anchor).withTurn(anchor, turn)
            .with(links = links + section, heldAims = heldAims + (anchor to end.away) + (switch to switchAim))
    }

    /** The ways through the switch at [anchor], whichever are laid; a lone branch is the left or the right by which side of the switch it leaves toward. */
    fun switchWaysAt(anchor: BlockPos): SwitchWays {
        val spans = linksAt(anchor).filter { it.gauge.isGravity }
        val branches = spans.filter { it.endAt(anchor).side == Side.FRONT }
        val rightLookingOut = switchRightLookingOut(anchor)
        fun howFarRight(branch: Link) = pointOf(branch.endAcrossFrom(anchor).anchor).subtract(pointOf(anchor)).dot(rightLookingOut)
        val leftThenRight = branches.sortedWith(compareBy(::howFarRight).thenBy { it.endAcrossFrom(anchor).anchor })
        val (left, right) = when (leftThenRight.size) {
            0 -> null to null
            1 -> leftThenRight.single().let { if (howFarRight(it) > 0) null to it else it to null }
            else -> leftThenRight.first() to leftThenRight.last()
        }
        return SwitchWays(spans.firstOrNull { it.endAt(anchor).side == Side.BACK }, left, right)
    }

    /**
     * The span of gravity track a ball that came in by [arrivedBy] leaves [leaving] by at [time]: the one there is; at a
     * switch, coming in by its one span, the branch it was set to then, and coming in by a branch, its one span only if that
     * branch is the one it was set to. Null where there is none to take.
     */
    fun gravitySpanLeaving(leaving: End, arrivedBy: Link, time: Long): Link? {
        val spans = linksAt(leaving).filter { it.gauge.isGravity }
        val setting = switches[leaving.anchor] ?: return spans.singleOrNull()
        val ways = switchWaysAt(leaving.anchor)
        val setTo = ways.setTo(setting.isThrownAt(time))
        val cameInByItsOneSpan = leaving.side == Side.FRONT
        return if (cameInByItsOneSpan) setTo else ways.stem?.takeIf { arrivedBy == setTo }
    }

    /**
     * Whether a ball that came in by [arrivedBy] meets the closed branch of the switch it leaves through [leaving] at [time]:
     * coming in by the branch it is not set to.
     */
    fun meetsAClosedBranch(leaving: End, arrivedBy: Link, time: Long): Boolean {
        val setting = switches[leaving.anchor] ?: return false
        val cameInByABranch = leaving.side == Side.BACK
        return cameInByABranch && arrivedBy != switchWaysAt(leaving.anchor).setTo(setting.isThrownAt(time))
    }

    fun withoutDismountStation(anchor: BlockPos): TrackNetwork = with(dismountStations = dismountStations - anchor)

    fun withHoldingDock(anchor: BlockPos): TrackNetwork = with(holdingDocks = holdingDocks + anchor)

    fun withoutHoldingDock(anchor: BlockPos): TrackNetwork = with(holdingDocks = holdingDocks - anchor)

    /** What the dock at [anchor] says of itself as a stop, kept here so it is read without loading the dock. */
    fun stopAt(anchor: BlockPos): StopSettings = stops[anchor] ?: StopSettings.PLAIN

    /** The name the dock at [anchor] has been given, if any. */
    fun nameOf(anchor: BlockPos): String? = stops[anchor]?.name

    /** Whether the anchor at [anchor] is a dock. */
    fun isADock(anchor: BlockPos): Boolean = anchor in stops

    fun withStop(anchor: BlockPos, stop: StopSettings): TrackNetwork = with(stops = stops + (anchor to stop))

    fun withoutStop(anchor: BlockPos): TrackNetwork = with(stops = stops - anchor)

    /** Whether a turntable pivots about the anchor at [anchor]. */
    fun isATurntable(anchor: BlockPos): Boolean = anchor in turntables

    /**
     * Whether track at [gauge] may be laid to or from [anchor]: not a turntable's, a spinner's or a switch's own, which take
     * track only at their snap points, nor gravity track's with track on both sides, which branches only at a switch, nor a
     * catch cone's but for the one span of gravity track.
     */
    fun takesTrackAt(anchor: BlockPos, gauge: Gauge): Boolean {
        val isAPivot = isATurntable(anchor) || anchor in spinners || anchor in switches
        val isGravityTrackRunningThrough = gauge.isGravity && Side.entries.all { linksAt(End(anchor, it)).isNotEmpty() }
        val isRefusedByACone = anchor in catchCones && (!gauge.isGravity || linksAt(anchor).isNotEmpty())
        return !isAPivot && !isGravityTrackRunningThrough && !isRefusedByACone
    }

    fun turntableAt(pivot: BlockPos): Turntable? = turntables[pivot]

    /** Whether [link] is one of a turntable's spokes. */
    fun isASpoke(link: Link): Boolean = isATurntable(link.from.anchor) || isATurntable(link.to.anchor)

    /**
     * The network with a turntable over the anchor at [pivot], or why there can be none: it must end a span running straight
     * and level along one of the eight headings, that span its deck's one half, and have nothing else but such a span as
     * long directly across from it, the other half. The anchors at the deck's ends hold their aims straight along it.
     */
    fun withTurntablePlaced(pivot: BlockPos, isSuspended: Boolean = false): Result<TrackNetwork, TurntableRefusal> {
        val spans = linksAt(pivot)
        val first = spans.firstOrNull()
        val isAPlainAnchor = pivot in anchors && !isATurntable(pivot) && transferAt(pivot) == null
        if (!isAPlainAnchor || first == null || spans.size > 2 || !isAStraightDeckHalf(first, pivot)) {
            return Result.Refused(TurntableRefusal.NOT_A_STRAIGHT_END)
        }
        if (first.gauge.isGravity) return Result.Refused(TurntableRefusal.ON_GRAVITY_TRACK)
        val reach = pointOf(first.endAcrossFrom(pivot).anchor).distanceTo(pointOf(pivot))
        val heading = nearestHeadingIndex(pointOf(first.endAcrossFrom(pivot).anchor).subtract(pointOf(pivot)))
        val other = spans.getOrNull(1)
        if (other != null) {
            val otherApart = pointOf(other.endAcrossFrom(pivot).anchor).subtract(pointOf(pivot))
            val isAcrossFromTheFirst = nearestHeadingIndex(otherApart) == (heading + HEADINGS / 2) % HEADINGS
            val isAsLong = abs(otherApart.length() - reach) < ALIGNED_WITHIN
            val isTheOtherHalf = isAStraightDeckHalf(other, pivot) && isAcrossFromTheFirst && isAsLong
            if (!isTheOtherHalf) return Result.Refused(TurntableRefusal.SIDES_DIFFER)
        }
        val placed = with(turntables = turntables + (pivot to Turntable(reach, first.gauge, heading, isSuspended = isSuspended)))
        val aims = spans.associate { spoke ->
            val end = spoke.endAcrossFrom(pivot)
            val outward = placed.headingFromTurntable(pivot, end.anchor)
            end.anchor to if (end.side == Side.BACK) outward else outward.reverse()
        }
        return Result.Done(placed.with(heldAims = heldAims + aims))
    }

    /**
     * Whether [link] runs from [pivot] straight and level along one of the eight headings, as a deck's half does, alone at its
     * far end.
     */
    private fun isAStraightDeckHalf(link: Link, pivot: BlockPos): Boolean {
        val far = link.endAcrossFrom(pivot)
        val apart = pointOf(far.anchor).subtract(pointOf(pivot))
        val length = apart.length()
        if (length < SHORTEST_DECK_HALF) return false
        val way = apart.normalize()
        val heading = headingOf(nearestHeadingIndex(apart))
        val isLevel = abs(apart.y) < ALIGNED_WITHIN
        val isAlongAHeading = heading.cross(apart).length() < ALIGNED_WITHIN
        val leavesStraight = outwardAt(link.endAt(pivot)).dot(way) > STRAIGHT
        val arrivesStraight = outwardAt(far).dot(way.reverse()) > STRAIGHT
        val isAloneThere = linksAt(far).size == 1 && transfers.none { it.from == far || it.to == far }
        return isLevel && isAlongAHeading && leavesStraight && arrivesStraight && isAloneThere
    }

    /** The headings about the turntable at [pivot] that have no spoke yet: where track may be attached to its deck. */
    fun freeHeadingsOf(pivot: BlockPos): List<Int> {
        if (!isATurntable(pivot)) return emptyList()
        val taken = linksAt(pivot).map { nearestHeadingIndex(pointOf(it.endAcrossFrom(pivot).anchor).subtract(pointOf(pivot))) }.toSet()
        return (0..<HEADINGS).filter { it !in taken }
    }

    /** The end of the turntable at [pivot]'s deck turned toward [heading]: where track is attached to it. */
    fun deckEndOf(pivot: BlockPos, heading: Int): Vec3? {
        val turntable = turntableAt(pivot) ?: return null
        return pointOf(pivot).add(headingOf(heading).scale(turntable.reach))
    }

    /**
     * The network with the anchor at [anchor], new and with no spans, attached to the turntable at [pivot]'s deck toward
     * [heading]: its track held at the deck's end there, its aim straight out along it, and a spoke from the pivot to it.
     */
    fun withDeckEnd(pivot: BlockPos, heading: Int, anchor: BlockPos): TrackNetwork {
        val turntable = turntableAt(pivot) ?: return this
        val end = deckEndOf(pivot, heading) ?: return this
        val turn = turnOf(anchor).movedTo(end.subtract(centreOf(anchor)))
        val spoke = Link(End(pivot, Side.FRONT), End(anchor, Side.BACK), turntable.gauge)
        return withAnchor(anchor).withTurn(anchor, turn)
            .with(links = links + spoke, heldAims = heldAims + (anchor to headingOf(heading)))
    }

    /** The network with the turntable at [pivot]'s deck lying along [heading]. */
    fun withDeckTurned(pivot: BlockPos, heading: Int): TrackNetwork {
        val turntable = turntableAt(pivot) ?: return this
        return with(turntables = turntables + (pivot to turntable.copy(heading = Math.floorMod(heading, HEADINGS))))
    }

    /** The network with the turntable at [pivot]'s [part] drawn in [block]'s texture, or its own where null. */
    fun withTurntableLook(pivot: BlockPos, part: TurntablePart, block: Block?): TrackNetwork {
        val turntable = turntableAt(pivot) ?: return this
        return with(turntables = turntables + (pivot to turntable.withLook(part, block)))
    }

    /** The block whose texture [link]'s rails, sleepers and clamps are drawn in, where one was given. */
    fun lookOf(link: Link): Block? = spanLooks[link.spanned]

    /** The network with [link] drawn in [block]'s texture, or its own where null. */
    /** The span running between the anchors [spanned], if any but a turntable's spoke does. */
    fun linkSpanning(spanned: Set<BlockPos>): Link? = linksBySpan[spanned]

    private val linksBySpan: Map<Set<BlockPos>, Link> by lazy {
        links.filterNot(::isASpoke).groupBy { it.spanned }.mapValues { (_, alike) -> alike.first() }
    }

    /** Where the span [support] grips holds it, for a support in [cell]; null where it no longer passes there. */
    fun supportPlaceOf(cell: BlockPos, support: RailSupport): SupportPlace? {
        val link = linkSpanning(support.spanned) ?: return null
        if (support.grip !in RailSupports.gripsOn(link.gauge)) return null
        return RailSupports.placeOf(spanTrackOf(link), link.gauge, cell, support.grip)
    }

    fun withSupport(cell: BlockPos, support: RailSupport): TrackNetwork = with(supports = supports + (cell to support))

    fun withoutSupport(cell: BlockPos): TrackNetwork = with(supports = supports - cell)

    fun withoutSupports(): TrackNetwork = if (supports.isEmpty()) this else with(supports = emptyMap())

    /** The support in [cell] drawn in [block]'s texture, or its own where null. */
    fun withSupportLook(cell: BlockPos, block: Block?): TrackNetwork {
        val support = supports[cell] ?: return this
        return with(supports = supports + (cell to support.copy(look = block)))
    }

    /** The anchor a one-way [link] runs toward; null where cars may run it either way. */
    fun oneWayTowardOf(link: Link): BlockPos? = oneWays[link.spanned]

    /** Whether a car may run [link] leaving [from]: any way, unless it is one-way toward [from]. */
    fun mayRunAlong(link: Link, from: BlockPos): Boolean {
        val toward = oneWayTowardOf(link) ?: return true
        return toward != from
    }

    /** The network with [link] one-way toward the anchor [toward], or either way where null. */
    fun withOneWay(link: Link, toward: BlockPos?): TrackNetwork =
        with(oneWays = if (toward == null) oneWays.filterKeys { it != link.spanned } else oneWays + (link.spanned to toward))

    fun withSpanLook(link: Link, block: Block?): TrackNetwork =
        with(spanLooks = if (block == null) spanLooks.filterKeys { it != link.spanned } else spanLooks + (link.spanned to block))

    fun turnOf(anchor: BlockPos): AnchorTurn = turns[anchor] ?: AnchorTurn.NONE

    fun withTurn(anchor: BlockPos, turn: AnchorTurn): TrackNetwork =
        with(turns = if (turn.isNone) turns - anchor else turns + (anchor to turn))

    /** The network with [anchor] aimed along [aim], as laying past it holds it, on any axis it is not turned on. */
    fun withAimHeld(anchor: BlockPos, aim: Vec3): TrackNetwork = with(heldAims = heldAims + (anchor to aim))

    /** The network with gravity track [link] made [gauge], open or closed, as it lies; supports gripping a rail it no longer has let go. */
    fun withSpanRegauged(link: Link, gauge: Gauge): TrackNetwork {
        val isBetweenGravityGauges = link.gauge.isGravity && gauge.isGravity && link.gauge != gauge
        if (!isBetweenGravityGauges || link !in links) return this
        return with(links = links.map { if (it == link) it.copy(gauge = gauge) else it })
    }

    /**
     * The network with a span from [from] to [to] laid whatever would refuse it, and that span. Where [holdsLaidTrack], each
     * end that has track already holds the aim it has, so its track keeps its shape. It leaves [from] as [leaving] says, and
     * reaches [to] as [sideReached] does, [isToNew] where [to] is only now placed.
     */
    fun withLink(
        from: BlockPos,
        to: BlockPos,
        gauge: Gauge,
        holdsLaidTrack: Boolean = true,
        leaving: Leaving = Leaving.TOWARD,
        lettingGoOf: Set<BlockPos> = emptySet(),
        isToNew: Boolean = false,
    ): Pair<TrackNetwork, Link> {
        val holding = if (holdsLaidTrack) withAimsHeldAt(listOf(from, to).filterNot { it in lettingGoOf }) else this
        val link = Link(End(from, holding.sideLeftBy(from, pointOf(to), leaving)), End(to, holding.sideReached(to, pointOf(from), isToNew)), gauge)
        return holding.with(links = links + link).centredOnTheirHoops(listOf(from, to)) to link
    }

    /** Each of [ends] that has track and holds no aim yet holding the one it has. */
    private fun withAimsHeldAt(ends: List<BlockPos>): TrackNetwork {
        val toHold = ends.filter { it !in heldAims && linksAt(it).isNotEmpty() }
        return if (toHold.isEmpty()) this else with(heldAims = heldAims + toHold.associateWith(::automaticAimOf))
    }

    /** The transfer leaving [anchor], if any. */
    fun transferAt(anchor: BlockPos): Transfer? = transfers.firstOrNull { it.touches(anchor) }

    /**
     * The side of [anchor] a transfer would leave by: the one side no span leaves it by, where it has spans on the other. A
     * turntable's pivot has none.
     */
    private fun freeSideOf(anchor: BlockPos): Side? {
        if (isATurntable(anchor)) return null
        val isFrontFree = linksAt(End(anchor, Side.FRONT)).isEmpty()
        val isBackFree = linksAt(End(anchor, Side.BACK)).isEmpty()
        return when {
            isFrontFree && !isBackFree -> Side.FRONT
            isBackFree && !isFrontFree -> Side.BACK
            else -> null
        }
    }

    /** Why no transfer can leave [anchor], whatever it would go to: only the end of a run of car track with none already may have one. */
    fun transferRefusalAt(anchor: BlockPos): LinkRefusal? = when {
        anchor !in anchors -> LinkRefusal.NOT_AN_ANCHOR
        linksAt(anchor).any { it.gauge.isGravity } -> LinkRefusal.TRANSFER_ON_GRAVITY_TRACK
        freeSideOf(anchor) == null || transferAt(anchor) != null -> LinkRefusal.NOT_A_TRACK_END
        else -> null
    }

    /** [from] and [to], each the end of a run of track, joined by a transfer, or why they cannot be. */
    fun transferred(from: BlockPos, to: BlockPos): Result<TrackNetwork, LinkRefusal> {
        val fromSide = freeSideOf(from)
        val toSide = freeSideOf(to)
        val isTooFar = pointOf(from).distanceTo(pointOf(to)) > MAX_TRANSFER
        val isTransferredAlready = transferAt(from) != null || transferAt(to) != null
        val isOnGravityTrack = (linksAt(from) + linksAt(to)).any { it.gauge.isGravity }
        val refusal = when {
            from !in anchors || to !in anchors -> LinkRefusal.NOT_AN_ANCHOR
            from == to -> LinkRefusal.SAME_ANCHOR
            fromSide == null || toSide == null || isTransferredAlready -> LinkRefusal.NOT_A_TRACK_END
            isTooFar -> LinkRefusal.TRANSFER_TOO_FAR
            isOnGravityTrack -> LinkRefusal.TRANSFER_ON_GRAVITY_TRACK
            else -> null
        }
        if (refusal != null || fromSide == null || toSide == null) return Result.Refused(refusal ?: LinkRefusal.NOT_A_TRACK_END)
        val transfer = Transfer(End(from, fromSide), End(to, toSide))
        return Result.Done(with(transfers = transfers + transfer))
    }

    /** [from] linked to [to] by a span with rails at [gauge], no longer than [longest], or why it cannot be. */
    fun linked(
        from: BlockPos,
        to: BlockPos,
        gauge: Gauge,
        longest: Double = MAX_SPAN,
        holdsLaidTrack: Boolean = true,
        leaving: Leaving = Leaving.TOWARD,
        lettingGoOf: Set<BlockPos> = emptySet(),
        isToNew: Boolean = false,
    ): Result<TrackNetwork, LinkRefusal> {
        val isTooFar = from.distSqr(to) > longest * longest
        val isLinkedAlready = linksAt(from).any { it.touches(to) }
        val (laid, link) = withLink(from, to, gauge, holdsLaidTrack, leaving, lettingGoOf, isToNew)
        fun isTakenByATransfer(end: End) = transfers.any { it.from == end || it.to == end }
        fun isTakenByASpoke(end: End) = linksAt(end).any(::isASpoke)
        fun isFullAt(end: End) = linksAt(end).size >= SPANS_A_SIDE || isTakenByATransfer(end) || isTakenByASpoke(end)
        val sideIsFull = isFullAt(link.from) || isFullAt(link.to)
        fun wouldBranchTooFarAt(end: End): Boolean {
            if (end.anchor in catchCones) return linksAt(end.anchor).isNotEmpty()
            val onThisSide = linksAt(end).size + 1
            if (switches[end.anchor] == null) return onThisSide > 1
            val mostOnThisSide = if (end.side == Side.FRONT) SWITCH_BRANCHES else 1
            return onThisSide > mostOnThisSide
        }
        val wouldBranchGravityTrack = gauge.isGravity && (wouldBranchTooFarAt(link.from) || wouldBranchTooFarAt(link.to))
        fun isCarTrackToACone(anchor: BlockPos) = !gauge.isGravity && anchor in catchCones
        fun meetsTheOtherKind(anchor: BlockPos) = isCarTrackToACone(anchor) || linksAt(anchor).any { it.gauge.isGravity != gauge.isGravity }
        val wouldMeetTheOtherKind = meetsTheOtherKind(from) || meetsTheOtherKind(to)
        val isCarTrackToASwitch = !gauge.isGravity && (from in switches || to in switches)
        val isTrackIntoASwitch = from in switches || to in switches
        val isTrackIntoASpinner = from in spinners || to in spinners
        val refusal = when {
            from !in anchors || to !in anchors -> LinkRefusal.NOT_AN_ANCHOR
            from == to -> LinkRefusal.SAME_ANCHOR
            isATurntable(from) || isATurntable(to) -> LinkRefusal.TURNTABLE_DECK
            isLinkedAlready -> LinkRefusal.ALREADY_LINKED
            isTooFar -> LinkRefusal.TOO_FAR
            sideIsFull -> LinkRefusal.SIDE_FULL
            wouldMeetTheOtherKind -> LinkRefusal.GRAVITY_TRACK_MEETS_CAR_TRACK
            isCarTrackToASwitch -> LinkRefusal.SWITCH_TAKES_ONLY_GRAVITY_TRACK
            isTrackIntoASpinner -> LinkRefusal.SPINNER_TAKES_TRACK_ABOUT_IT
            isTrackIntoASwitch -> LinkRefusal.SWITCH_TAKES_TRACK_AT_ITS_ENDS
            wouldBranchGravityTrack -> LinkRefusal.GRAVITY_TRACK_BRANCHING
            else -> null
        }
        return if (refusal != null) Result.Refused(refusal) else Result.Done(laid)
    }

    /** The way [anchor] is aimed: as a player turned it, and on any axis they did not, as it holds or [automaticAimOf] has it. */
    fun aimOf(anchor: BlockPos): Vec3 = turnOf(anchor).aimed(heldAims[anchor] ?: automaticAimOf(anchor))

    /**
     * The way [anchor] would aim itself: from the middle of the anchors behind it to the middle of those ahead, or straight
     * at either where it has only one side, as a line through points is smoothest drawn. At the end of its one span, from an
     * anchor holding its aim, it aims on round the arc that span begins there.
     */
    fun automaticAimOf(anchor: BlockPos): Vec3 {
        val here = pointOf(anchor)
        val ahead = middleOfNeighbours(End(anchor, Side.FRONT))
        val behind = middleOfNeighbours(End(anchor, Side.BACK))
        val onward = onRoundTheArcTo(anchor)
        val aim = when {
            ahead != null && behind != null -> ahead.subtract(behind)
            ahead != null -> onward?.reverse() ?: ahead.subtract(here)
            behind != null -> onward ?: here.subtract(behind)
            else -> UNAIMED
        }
        return if (aim.lengthSqr() < TOO_SHORT) UNAIMED else aim.normalize()
    }

    /**
     * The way on at [anchor] round the arc its one span begins at the anchor across it, where that anchor holds its aim: the
     * way the span leaves there, turned about the straight line between the two as a circle's arc turns. Null otherwise.
     */
    private fun onRoundTheArcTo(anchor: BlockPos): Vec3? {
        val link = linksAt(anchor).singleOrNull() ?: return null
        val across = link.endAcrossFrom(anchor)
        if (across.anchor !in heldAims) return null
        val leaving = outwardOf(link, across.anchor)
        val chord = pointOf(anchor).subtract(pointOf(across.anchor))
        if (chord.lengthSqr() < TOO_SHORT) return null
        val straight = chord.normalize()
        return straight.scale(2 * leaving.dot(straight)).subtract(leaving)
    }

    private fun middleOfNeighbours(end: End): Vec3? {
        val neighbours = linksAt(end).map { pointOf(it.endAcrossFrom(end.anchor).anchor) }
        if (neighbours.isEmpty()) return null
        return neighbours.reduce(Vec3::add).scale(1.0 / neighbours.size)
    }

    /** The way track leaves through [end]. */
    fun outwardAt(end: End): Vec3 = aimOf(end.anchor).let { if (end.side == Side.FRONT) it else it.reverse() }

    /** The way [link] leaves [anchor]: through its end there, or, at a turntable's pivot, straight out toward its own heading. */
    fun outwardOf(link: Link, anchor: BlockPos): Vec3 =
        if (isATurntable(anchor)) headingFromTurntable(anchor, link.endAcrossFrom(anchor).anchor) else outwardAt(link.endAt(anchor))

    /** The heading a spoke from the turntable at [pivot] to [toward] leaves it by: the nearest of the eight about it. */
    fun headingFromTurntable(pivot: BlockPos, toward: BlockPos): Vec3 =
        headingOf(nearestHeadingIndex(pointOf(toward).subtract(pointOf(pivot))))

    /** The way a span from [anchor] to [point] would leave it, as [leaving] says. */
    fun outwardLeaving(anchor: BlockPos, point: Vec3, leaving: Leaving): Vec3 = outwardAt(End(anchor, sideLeftBy(anchor, point, leaving)))

    /** The side of [anchor] a span to [point] leaves by, as [leaving] says. */
    private fun sideLeftBy(anchor: BlockPos, point: Vec3, leaving: Leaving): Side {
        val facing = sideToward(anchor, point)
        val free = freeSideOf(anchor) ?: facing
        return when (leaving) {
            Leaving.TOWARD -> facing
            Leaving.FREE_SIDE -> free
            Leaving.OTHER_SIDE -> free.opposite
        }
    }

    /**
     * The side of [anchor] a span from [point] reaches it by. One that [isNew], or that is pitched with its heading left to the
     * track, is reached from behind however it is turned, so that turning it turns the track there and never swaps its ends.
     */
    private fun sideReached(anchor: BlockPos, point: Vec3, isNew: Boolean): Side {
        val isPitchedAlongTheTrack = headsAlongItsTrack(anchor) && turnOf(anchor).pitch != null && linksAt(anchor).isEmpty()
        return if (isNew || isPitchedAlongTheTrack) Side.BACK else sideToward(anchor, point)
    }

    /** Whether [anchor]'s heading is left to the track laid at it: neither turned nor held, nor upright, where it has none. */
    private fun headsAlongItsTrack(anchor: BlockPos): Boolean {
        val turn = turnOf(anchor)
        val isUpright = abs(turn.pitch ?: 0) == Axis.PITCH.mostSteps
        return turn.yaw == null && anchor !in heldAims && !isUpright && !isATurntable(anchor)
    }

    /** The side of [anchor] that faces [point], whichever way round track was laid to it. */
    private fun sideToward(anchor: BlockPos, point: Vec3): Side {
        if (isATurntable(anchor)) return Side.FRONT
        val toPoint = point.subtract(pointOf(anchor))
        if (linksAt(anchor).isEmpty()) return firstSideToward(anchor, toPoint)
        val isAhead = aimOf(anchor).dot(toPoint) >= 0
        return if (isAhead) Side.FRONT else Side.BACK
    }

    /**
     * The side of [anchor], with no spans yet, that a first span [toPoint] would leave facing it by once laid, as the anchor
     * is turned and its aim then follows that span: the front, where its heading is left to the track or how it is turned
     * leaves both sides facing it alike.
     */
    private fun firstSideToward(anchor: BlockPos, toPoint: Vec3): Side {
        if (toPoint.lengthSqr() < TOO_SHORT || headsAlongItsTrack(anchor)) return Side.FRONT
        val toward = toPoint.normalize()
        fun aimLeftToTheAnchor(side: Side): Vec3 = heldAims[anchor] ?: if (side == Side.FRONT) toward else toward.reverse()
        fun leavingBy(side: Side): Vec3 = turnOf(anchor).aimed(aimLeftToTheAnchor(side)).let { if (side == Side.FRONT) it else it.reverse() }
        val backFacesItBetter = leavingBy(Side.BACK).dot(toPoint) > leavingBy(Side.FRONT).dot(toPoint) + FACES_ALIKE_WITHIN
        return if (backFacesItBetter) Side.BACK else Side.FRONT
    }

    /** Where [link] runs from and to, and the way it runs at each. */
    fun pointsOf(link: Link): List<TrackPoint> = listOf(
        pointAt(link.from.anchor, outwardOf(link, link.from.anchor)),
        pointAt(link.to.anchor, outwardOf(link, link.to.anchor).reverse()),
    )

    /** A short length of track leaving [anchor] through its [side]: what shows the way an anchor with no spans points. */
    fun stubOf(anchor: BlockPos, side: Side, length: Double): List<TrackPoint> {
        val outward = outwardAt(End(anchor, side))
        val start = pointAt(anchor, outward)
        return listOf(start, start.copy(at = start.at.add(outward.scale(length))))
    }

    /** Where [anchor] holds its track: its middle, moved as it was turned. */
    fun pointOf(anchor: BlockPos): Vec3 = centreOf(anchor).add(turnOf(anchor).offset)

    /**
     * [anchor] as a point on track running [toward], rolled as it was turned, to the right of the way it is aimed; and
     * which way is right there, from the way it was turned to head, should it run straight up.
     */
    private fun pointAt(anchor: BlockPos, toward: Vec3): TrackPoint {
        val turn = turnOf(anchor)
        val runsTheWayItIsAimed = toward.dot(aimOf(anchor)) >= 0
        val sign = if (runsTheWayItIsAimed) 1.0 else -1.0
        val rightWhereUpright = turn.headingIfTurned?.cross(UPRIGHT)?.scale(sign)
        return TrackPoint(pointOf(anchor), toward, turn.rollRadians * sign, rightWhereUpright)
    }

    /**
     * The run of track through [anchor] with no junction in it, or null where it has no spans. It runs out each side of
     * [anchor] until an anchor with a junction, a turntable, track built another way, or its own beginning.
     */
    fun chainThrough(anchor: BlockPos, gauge: Gauge? = null): Chain? {
        val first = linksAt(anchor).firstOrNull { gauge == null || it.gauge == gauge } ?: return null
        val behind = runFrom(anchor, Side.BACK, first.gauge)
        val ahead = runFrom(anchor, Side.FRONT, first.gauge)
        val anchors = behind.reversed() + anchor + ahead.filterNot { it in behind }
        return if (anchors.size >= 2) Chain(anchors, first.gauge) else null
    }

    /** The anchors reached leaving [start] through [side], in order, while the way on is a single span with rails at [gauge]. */
    private fun runFrom(start: BlockPos, side: Side, gauge: Gauge): List<BlockPos> {
        val reached = mutableListOf<BlockPos>()
        var leaving = End(start, side)
        while (true) {
            val link = linksAt(leaving).singleOrNull()?.takeIf { it.gauge == gauge } ?: break
            val arriving = link.endAcrossFrom(leaving.anchor)
            val isBackAtTheStart = arriving.anchor == start || arriving.anchor in reached
            if (isBackAtTheStart) break
            reached += arriving.anchor
            if (isATurntable(arriving.anchor)) break
            val onward = End(arriving.anchor, arriving.side.opposite)
            val isAJunction = linksAt(arriving).size > 1 || linksAt(onward).size > 1
            if (isAJunction) break
            leaving = onward
        }
        return reached
    }

    /**
     * The runs of track a car on the chain through [anchor] can reach, crossing transfers, in the order a car would ride
     * them, the chain through [anchor] run like [route]; and which of them that chain is. Null where [anchor] has no spans
     * with rails at [gauge].
     */
    fun legsThrough(anchor: BlockPos, gauge: Gauge? = null, route: List<BlockPos> = emptyList()): Legs? {
        val middle = chainThrough(anchor, gauge)?.orientedLike(route) ?: return null
        val reached = middle.anchors.toMutableSet()
        fun beyond(end: BlockPos): Chain? {
            val across = transferAt(end)?.anchorAcrossFrom(end)?.takeIf { it !in reached } ?: return null
            val chain = chainThrough(across)?.startingAt(across)?.takeIf { next -> next.anchors.none { it in reached } } ?: return null
            reached += chain.anchors
            return chain
        }
        val after = generateSequence(beyond(middle.anchors.last())) { beyond(it.anchors.last()) }.toList()
        val before = generateSequence(beyond(middle.anchors.first())) { beyond(it.anchors.last()) }.toList()
        val runBefore = before.map { it.copy(anchors = it.anchors.reversed()) }.reversed()
        return Legs(runBefore + middle + after, runBefore.size)
    }

    /** The track along [chain], each anchor aimed the way the chain runs through it. */
    /**
     * The anchors at which this network differs from [before]: added or taken away, or with a span, a transfer, a turn, a held
     * aim or a turntable there changed.
     */
    fun anchorsChangedFrom(before: TrackNetwork): Set<BlockPos> {
        val changed = HashSet<BlockPos>()
        changed += anchors - before.anchors
        changed += before.anchors - anchors
        fun <T> onlyInOne(now: List<T>, then: List<T>): List<T> {
            val nowSet = now.toHashSet()
            val thenSet = then.toHashSet()
            return now.filter { it !in thenSet } + then.filter { it !in nowSet }
        }
        onlyInOne(links, before.links).forEach { changed += listOf(it.from.anchor, it.to.anchor) }
        onlyInOne(transfers, before.transfers).forEach { changed += listOf(it.from.anchor, it.to.anchor) }
        fun <T> keysChanged(now: Map<BlockPos, T>, then: Map<BlockPos, T>) = (now.keys + then.keys).filter { now[it] != then[it] }
        changed += keysChanged(turns, before.turns)
        changed += keysChanged(heldAims, before.heldAims)
        changed += keysChanged(turntables, before.turntables)
        return changed
    }

    /** The track laid along [chain], made once for this network, since a track works out its own lean as it is first asked. */
    fun trackOf(chain: Chain): Track = tracksMade.computeIfAbsent(chain, ::trackLaidAlong)

    /**
     * The track of [link] alone, run from its first end to its second, carrying on the way up the span before it in its run
     * of track left off: so that up carries on through anchors past upright, as over the top of a loop, where a span worked
     * out alone would turn the right way up again.
     */
    fun spanTrackOf(link: Link): Track {
        spanTracksMade[link]?.let { return it }
        spanTracksMade.putAll(framedRunThrough(link))
        return spanTracksMade[link] ?: Track(pointsOf(link))
    }

    /** Each span of the run of track [link] lies in, from its beginning, each starting with right as the one before ended it. */
    private fun framedRunThrough(link: Link): Map<Link, Track> {
        val run = chainThrough(link.from.anchor, link.gauge) ?: return emptyMap()
        val beginsAtAHoop = isAnUprightSpinnerPoint(run.anchors.first())
        val endsAtAHoop = isAnUprightSpinnerPoint(run.anchors.last())
        val framedFrom = if (endsAtAHoop && !beginsAtAHoop) run.anchors.reversed() else run.anchors
        val framed = HashMap<Link, Track>()
        val rolls = pointsAlong(framedFrom, run.gauge).map(TrackPoint::roll)
        framedFrom.zipWithNext().foldIndexed(null as Vec3?) { index, rightArriving, (here, next) ->
            val span = linksAt(here).first { it.touches(next) && it.gauge == run.gauge }
            val from = pointAt(here, outwardOf(span, here)).copy(roll = rolls[index])
            val to = pointAt(next, outwardOf(span, next).reverse()).copy(roll = rolls[index + 1])
            val onward = trackStartingRightAs(listOf(from, to), rightArriving)
            val rightAtNext = onward.rightAt(onward.length)
            val runsWithTheRun = span.from.anchor == here
            framed[span] = if (runsWithTheRun) onward else trackStartingRightAs(listOf(to, from).map { it.copy(toward = it.toward.reverse(), roll = -it.roll) }, rightAtNext.reverse())
            rightAtNext
        }
        return framed
    }

    private fun trackStartingRightAs(points: List<TrackPoint>, right: Vec3?): Track =
        trackThrough(if (right == null) points else listOf(points.first().copy(rightWhereUpright = right)) + points.drop(1))

    /** How long the track of [link] is, worked out once for this network. */
    fun lengthOf(link: Link): Double = lengthsMade.computeIfAbsent(link) { Track(pointsOf(it)).length }

    private fun trackLaidAlong(chain: Chain): Track = Track(pointsAlong(chain.anchors))

    /** The points track runs through along [anchors], each the way up the whole run has it there. */
    private fun pointsAlong(anchors: List<BlockPos>, gauge: Gauge? = null): List<TrackPoint> = WayUp.along(
        anchors.mapIndexed { index, anchor ->
            val isLast = index == anchors.lastIndex
            val neighbour = if (isLast) anchors[index - 1] else anchors[index + 1]
            val link = linksAt(anchor).first { it.touches(neighbour) && (gauge == null || it.gauge == gauge) }
            val toNeighbour = outwardOf(link, anchor)
            val point = pointAt(anchor, if (isLast) toNeighbour.reverse() else toNeighbour)
            WayUp.Turned(point, isRollSet = turnOf(anchor).roll != null, isWhereItBegins = isAnUprightSpinnerPoint(anchor))
        },
    )

    /**
     * How far [anchor] is rolled to the right of the way it is aimed, in radians, as it stands: as it was turned, or upside down
     * or not as the track through it is, where it was not.
     */
    fun rollStandingAt(anchor: BlockPos): Double {
        val turn = turnOf(anchor)
        if (turn.roll != null || isATurntable(anchor)) return turn.rollRadians
        val run = chainThrough(anchor) ?: return 0.0
        val track = trackOf(run)
        val isUpsideDown = track.frameAt(track.distanceToPoint(run.anchors.indexOf(anchor))).up.y < UPSIDE_DOWN_BELOW
        return if (isUpsideDown) Math.PI else 0.0
    }

    /** How far along [track], laid along [chain], [anchor] is. */
    fun distanceAlong(chain: Chain, track: Track, anchor: BlockPos): Double? {
        val index = chain.anchors.indexOf(anchor).takeIf { it >= 0 } ?: return null
        return track.distanceToPoint(index)
    }

    sealed interface Result<out T, out R> {
        data class Done<T>(val value: T) : Result<T, Nothing>
        data class Refused<R>(val why: R) : Result<Nothing, R>
    }

    companion object {
        /** How many spans may meet one side of an anchor: left, centre and right. */
        const val SPANS_A_SIDE = 3

        /** How many level headings a turntable turns to, an eighth of a turn apart. */
        const val HEADINGS = 8
        private const val EIGHTH_OF_A_TURN = Math.PI / 4

        /** How far off straight, level and along a heading a deck's half may be, in blocks, and how nearly straight its ends run. */
        private const val ALIGNED_WITHIN = 0.1
        private const val STRAIGHT = 0.9995
        private const val SHORTEST_DECK_HALF = 1.0

        /** Heading [index] of the eight a turntable turns to, round from east toward south. */
        /** How many headings a spinner throws toward and catches from, one for each of its hoops. */
        const val SPINNER_HEADINGS = SpinnerHoops.COUNT

        /** The angle of a spinner's heading [index], from east toward south, in radians. */
        fun spinnerHeadingAngleOf(index: Int): Double = index * 2 * Math.PI / SPINNER_HEADINGS

        fun spinnerHeadingOf(index: Int): Vec3 = spinnerHeadingAngleOf(index).let { Vec3(cos(it), 0.0, sin(it)) }

        fun headingOf(index: Int): Vec3 {
            val angle = index * EIGHTH_OF_A_TURN
            return Vec3(cos(angle), 0.0, sin(angle))
        }

        /** The index of the heading nearest [way], seen from above. */
        fun nearestHeadingIndex(way: Vec3): Int = Math.floorMod(Math.round(Mth.atan2(way.z, way.x) / EIGHTH_OF_A_TURN).toInt(), HEADINGS)

        /** How far apart two anchors may be linked, in blocks. */
        const val MAX_SPAN = 32.0

        /**
         * How far apart the track at two anchors joined by a transfer may be, in blocks: as far as a span, only so that track
         * far apart is not joined by mistake. How far a car may move across one is a matter for each car (see LineRoutes).
         */
        const val MAX_TRANSFER = MAX_SPAN

        private const val TOO_SHORT = 1.0e-6

        /** How far down the way up of track is to point where it counts as upside down. */
        private const val UPSIDE_DOWN_BELOW = -0.1
        private val UNAIMED = Vec3(0.0, 0.0, 1.0)

        /** How far, squared, the end of an anchor's aim moves before it counts as aimed otherwise. */
        private const val AIM_MOVED = 1.0e-12
        private val EASTWARD = Vec3(1.0, 0.0, 0.0)

        /** How far from its middle a spinner throws a ball, to where its exits' track begins. */
        const val SPINNER_REACH = 6.0

        /**
         * How far beneath and over the middle of a ball held in a spinner's hoop the middle of one at the end of track attached
         * there is: track beneath runs up to the hoop, and track over it down to just over the ball it holds.
         */
        const val SPINNER_GAP_BENEATH = 0.75
        const val SPINNER_GAP_OVER = 0.5

        /** How near upright an anchor's held aim is to be a spinner's point beneath or over a hoop. */
        private const val UPRIGHT_ENOUGH = 0.99
        private const val LANDING_WAY_REFINED = 3
        private const val CENTRED_REFINED = 2

        /** How far along from a spinner's upright point its track's bend is read, in blocks, and how slight a bend is read as none. */
        private const val BEND_SAMPLED_AT = 2.0
        private const val BEND_TOO_SLIGHT = 1.0e-6

        /** How far from a spinner's middle its hoops stand. */
        const val SPINNER_HOOP_REACH = 2.75

        /** How far either way of where it meets its track a booster or a detector works it. */
        const val BENEATH_TRACK_REACH = 0.5

        /** How many spans of gravity track a switch takes on its branching side. */
        const val SWITCH_BRANCHES = 2

        /** How far back a switch's fixed way in reaches, and how far out and to each side its fixed branches end, in blocks. */
        const val SWITCH_STEM_REACH = 2.0
        const val SWITCH_BRANCH_ALONG = 5.0
        const val SWITCH_BRANCH_ASIDE = 1.5

        /** How far a switch's branches splay from straight out of its front, each way, end to end, in radians. */
        val SWITCH_SPLAY = atan2(SWITCH_BRANCH_ASIDE, SWITCH_BRANCH_ALONG)

        /** How much nearer the back of an anchor must face a first span than its front before the span takes the back. */
        private const val FACES_ALIKE_WITHIN = 1.0e-6
        private val UPRIGHT = Vec3(0.0, 1.0, 0.0)

        val EMPTY = TrackNetwork(emptySet(), emptyList())

        private data class AimHeld(val anchor: BlockPos, val aim: Vec3)

        /** A span's look as saved: [block] is empty where the block it was given is no longer in the game. */
        private data class SpanLook(val spanned: List<BlockPos>, val block: Optional<Block>)

        private val SPAN_LOOK_CODEC: Codec<SpanLook> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.listOf().fieldOf("span").forGetter(SpanLook::spanned),
                BuiltInRegistries.BLOCK.byNameCodec().lenientOptionalFieldOf("block").forGetter(SpanLook::block),
            ).apply(instance, ::SpanLook)
        }

        private val AIM_HELD_CODEC: Codec<AimHeld> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.fieldOf("anchor").forGetter(AimHeld::anchor),
                Vec3.CODEC.fieldOf("aim").forGetter(AimHeld::aim),
            ).apply(instance, ::AimHeld)
        }

        fun centreOf(anchor: BlockPos): Vec3 = Vec3.atCenterOf(anchor)

        private data class OneWay(val spanned: List<BlockPos>, val toward: BlockPos)

        private val ONE_WAY_CODEC: Codec<OneWay> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.listOf().fieldOf("span").forGetter(OneWay::spanned),
                BlockPos.CODEC.fieldOf("toward").forGetter(OneWay::toward),
            ).apply(instance, ::OneWay)
        }

        /** What came first: a record codec holds sixteen fields at most, so the rest are kept beside these, in the same map. */
        private val FIRST_SIXTEEN: MapCodec<TrackNetwork> = RecordCodecBuilder.mapCodec { instance ->
            instance.group(
                BlockPos.CODEC.listOf().fieldOf("anchors").forGetter { it.anchors.toList() },
                Link.CODEC.listOf().fieldOf("links").forGetter(TrackNetwork::links),
                TurnAt.CODEC.listOf().optionalFieldOf("turns", emptyList()).forGetter { network ->
                    network.turns.map { (anchor, turn) -> TurnAt(anchor, turn) }
                },
                Transfer.CODEC.listOf().optionalFieldOf("transfers", emptyList()).forGetter(TrackNetwork::transfers),
                StopAt.CODEC.listOf().optionalFieldOf("stops", emptyList()).forGetter { network ->
                    network.stops.map { (anchor, stop) -> StopAt(anchor, stop) }
                },
                AIM_HELD_CODEC.listOf().optionalFieldOf("held_aims", emptyList()).forGetter { network ->
                    network.heldAims.map { (anchor, aim) -> AimHeld(anchor, aim) }
                },
                TurntableAt.CODEC.listOf().optionalFieldOf("turntable_decks", emptyList()).forGetter { network ->
                    network.turntables.map { (pivot, turntable) -> TurntableAt(pivot, turntable) }
                },
                BlockPos.CODEC.listOf().optionalFieldOf("holding_docks", emptyList()).forGetter { it.holdingDocks.toList() },
                OrientationBoundaryAt.CODEC.listOf().optionalFieldOf("orientation_boundaries", emptyList()).forGetter { network ->
                    network.orientationBoundaries.map { (anchor, locksOn) -> OrientationBoundaryAt(anchor, locksOn) }
                },
                SPAN_LOOK_CODEC.listOf().optionalFieldOf("span_looks", emptyList()).forGetter { network ->
                    network.spanLooks.map { (spanned, block) -> SpanLook(spanned.toList(), Optional.of(block)) }
                },
                RailSupports.SupportAt.CODEC.listOf().optionalFieldOf("supports", emptyList()).forGetter { network ->
                    network.supports.map { (cell, support) -> RailSupports.SupportAt(cell, support.spanned.toList(), support.grip, Optional.ofNullable(support.look)) }
                },
                BlockPos.CODEC.listOf().optionalFieldOf("dismount_stations", emptyList()).forGetter { it.dismountStations.toList() },
                SwitchAt.CODEC.listOf().optionalFieldOf("switches", emptyList()).forGetter { network ->
                    network.switches.map { (anchor, setting) -> SwitchAt(anchor, setting) }
                },
                BoosterAt.CODEC.listOf().optionalFieldOf("boosters", emptyList()).forGetter { network ->
                    network.boosters.map { (cell, booster) -> BoosterAt(cell, booster.spanned.toList(), booster.pushesToward, booster.power, booster.strength) }
                },
                DetectorAt.CODEC.listOf().optionalFieldOf("detectors", emptyList()).forGetter { network ->
                    network.detectors.map { (cell, spanned) -> DetectorAt(cell, spanned.toList()) }
                },
                SpinnerAt.CODEC.listOf().optionalFieldOf("spinners", emptyList()).forGetter { network ->
                    network.spinners.map { (anchor, spinner) -> SpinnerAt(anchor, spinner) }
                },
            ).apply(instance) { anchors, links, turns, transfers, stops, held, turntables, holdingDocks, boundaries, looks, supports, stations, switches, boosters, detectors, spinners ->
                TrackNetwork(
                    anchors.toSet(), links, turns.associate { it.anchor to it.turn }, transfers, stops.associate { it.anchor to it.stop },
                    held.associate { it.anchor to it.aim }, turntables.associate { it.pivot to it.turntable }, holdingDocks.toSet(),
                    boundaries.associate { it.anchor to it.locksOn }, looks.mapNotNull { look -> look.block.orElse(null)?.let { look.spanned.toSet() to it } }.toMap(),
                    supports.associate { it.cell to RailSupport(it.spanned.toSet(), it.grip, it.look.orElse(null)) },
                    stations.toSet(), switches.associate { it.anchor to it.setting },
                    boosters.associate { it.cell to Booster(it.spanned.toSet(), it.pushesToward, it.power, it.strength) },
                    detectors.associate { it.cell to it.spanned.toSet() },
                    spinners.associate { it.anchor to it.spinner },
                )
            }
        }

        val CODEC: Codec<TrackNetwork> = RecordCodecBuilder.create { instance ->
            instance.group(
                FIRST_SIXTEEN.forGetter { it },
                ONE_WAY_CODEC.listOf().optionalFieldOf("one_ways", emptyList()).forGetter { network ->
                    network.oneWays.map { (spanned, toward) -> OneWay(spanned.toList(), toward) }
                },
                BlockPos.CODEC.listOf().optionalFieldOf("catch_cones", emptyList()).forGetter { it.catchCones.toList() },
            ).apply(instance) { network, oneWays, catchCones ->
                network.with(oneWays = oneWays.associate { it.spanned.toSet() to it.toward }, catchCones = catchCones.toSet())
            }
        }
    }
}

/** The runs of track a car can reach across transfers, in the order it rides them, and which of them it started from. */
data class Legs(val chains: List<Chain>, val startedFrom: Int)

/** Where track is attached to a spinner toward a heading: beneath the hoop facing it, over it, or out where a ball is thrown to. */
enum class SpinnerPoint { BELOW, ABOVE, OUTER }

/** One of a switch's three fixed sections: its way in at its back, or the left or right branch out of its front, looking out. */
enum class SwitchWay { STEM, LEFT, RIGHT }

/** Where a switch's fixed section ends, [at], and the way it runs there, [away] from the switch. */
data class SwitchEnd(val at: Vec3, val away: Vec3)

/**
 * How a switch is set: over to its right branch where [isThrown], to its left otherwise; and when it was [thrownOver] lately,
 * so a ball's run worked out across those times takes the way it was set at each, wherever it is worked out.
 */
data class SwitchSetting(val isThrown: Boolean = false, val thrownOver: List<Long> = emptyList()) {

    /** How it was set for a ball passing at [time]: as it is now, turned back once for each time it was thrown since. */
    fun isThrownAt(time: Long): Boolean = RecentChanges.wasAt(isThrown, thrownOver, time)

    /** Thrown over at [time], forgetting throws too long before to matter to any run still being worked out. */
    fun thrownOverAt(time: Long): SwitchSetting = SwitchSetting(!isThrown, RecentChanges.with(thrownOver, time))

    companion object {
        val CODEC: Codec<SwitchSetting> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.BOOL.optionalFieldOf("thrown", false).forGetter(SwitchSetting::isThrown),
                Codec.LONG.listOf().optionalFieldOf("thrown_over", emptyList()).forGetter(SwitchSetting::thrownOver),
            ).apply(instance, ::SwitchSetting)
        }
    }
}

/** What a switch or a booster keeps of the times it changed lately, so a ball's run worked out across them comes out alike anywhere. */
object RecentChanges {
    /** How long a change is remembered: well past how long a ball's run is worked out from one start. */
    const val REMEMBERED_FOR = 600L

    /** Whether something that is [isNow], and changed at [changes], was so at [time]: turned back once for each change since. */
    fun wasAt(isNow: Boolean, changes: List<Long>, time: Long): Boolean = isNow != (changes.count { it > time } % 2 == 1)

    /** [changes] with one more at [time], forgetting those too long before to matter. */
    fun with(changes: List<Long>, time: Long): List<Long> = changes.filter { it > time - REMEMBERED_FOR } + time
}

/** Whether a booster is powered, and when that changed lately. */
data class BoosterPower(val isPowered: Boolean = false, val changedAt: List<Long> = emptyList()) {
    fun isPoweredAt(time: Long): Boolean = RecentChanges.wasAt(isPowered, changedAt, time)

    fun switchedAt(time: Long): BoosterPower = BoosterPower(!isPowered, RecentChanges.with(changedAt, time))

    companion object {
        val CODEC: Codec<BoosterPower> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.BOOL.optionalFieldOf("powered", false).forGetter(BoosterPower::isPowered),
                Codec.LONG.listOf().optionalFieldOf("changed_at", emptyList()).forGetter(BoosterPower::changedAt),
            ).apply(instance, ::BoosterPower)
        }
    }
}

/** A strength a booster had until [until], a level's game time. */
data class StrengthUntil(val until: Long, val percent: Int) {
    companion object {
        val CODEC: Codec<StrengthUntil> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.LONG.fieldOf("until").forGetter(StrengthUntil::until),
                Codec.INT.fieldOf("percent").forGetter(StrengthUntil::percent),
            ).apply(instance, ::StrengthUntil)
        }
    }
}

/** How hard a booster pushes when powered, in hundredths of its full push, and what it was set to lately. */
data class BoosterStrength(val percent: Int = FULL, val earlier: List<StrengthUntil> = emptyList()) {
    fun percentAt(time: Long): Int = earlier.firstOrNull { time < it.until }?.percent ?: percent

    fun setTo(next: Int, time: Long): BoosterStrength =
        BoosterStrength(next, (earlier + StrengthUntil(time, percent)).filter { it.until > time - RecentChanges.REMEMBERED_FOR })

    companion object {
        /** The most a booster may be set to: by itself, and powered by arc crystal, plain and supercharged. */
        const val FULL = 100
        const val WITH_CRYSTAL = 150
        const val WITH_SUPERCHARGED_CRYSTAL = 250

        val CODEC: Codec<BoosterStrength> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.INT.optionalFieldOf("percent", FULL).forGetter(BoosterStrength::percent),
                StrengthUntil.CODEC.listOf().optionalFieldOf("earlier", emptyList()).forGetter(BoosterStrength::earlier),
            ).apply(instance, ::BoosterStrength)
        }
    }
}

/**
 * A booster beneath the span between the anchors [spanned]: powered, it pushes a ball the way it rolls, or from rest toward
 * the anchor [pushesToward]; unpowered, or set to nothing, it brakes it.
 */
data class Booster(
    val spanned: Set<BlockPos>,
    val pushesToward: BlockPos,
    val power: BoosterPower = BoosterPower(),
    val strength: BoosterStrength = BoosterStrength(),
) {
    /** How hard it pushes at [time], 1 being its full push; none where it brakes. */
    fun pushAt(time: Long): Double = if (power.isPoweredAt(time)) strength.percentAt(time).toDouble() / BoosterStrength.FULL else 0.0

    val isPushing: Boolean get() = power.isPowered && strength.percent > 0
}

/** The stretch of a span from [from] to [to] along it that the booster in [cell] works, [forward] being the way it pushes from rest along the span. */
data class BoosterStretch(val cell: BlockPos, val booster: Booster, val from: Double, val to: Double, val forward: Double)

private data class BoosterAt(
    val cell: BlockPos,
    val spanned: List<BlockPos>,
    val pushesToward: BlockPos,
    val power: BoosterPower,
    val strength: BoosterStrength,
) {
    companion object {
        val CODEC: Codec<BoosterAt> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.fieldOf("cell").forGetter(BoosterAt::cell),
                BlockPos.CODEC.listOf().fieldOf("span").forGetter(BoosterAt::spanned),
                BlockPos.CODEC.fieldOf("pushes_toward").forGetter(BoosterAt::pushesToward),
                BoosterPower.CODEC.optionalFieldOf("power", BoosterPower()).forGetter(BoosterAt::power),
                BoosterStrength.CODEC.optionalFieldOf("strength", BoosterStrength()).forGetter(BoosterAt::strength),
            ).apply(instance, ::BoosterAt)
        }
    }
}

/** Which exit a spinner throws to, toward one of the eight level headings, and which way round it spins a ball first. */
data class SpinnerSetting(val exit: Int = 0, val isClockwise: Boolean = true) {
    companion object {
        val CODEC: Codec<SpinnerSetting> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.INT.optionalFieldOf("exit", 0).forGetter(SpinnerSetting::exit),
                Codec.BOOL.optionalFieldOf("clockwise", true).forGetter(SpinnerSetting::isClockwise),
            ).apply(instance, ::SpinnerSetting)
        }
    }
}

/** A setting a spinner held until [until], a level's game time. */
data class HeldUntil(val until: Long, val setting: SpinnerSetting) {
    companion object {
        val CODEC: Codec<HeldUntil> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.LONG.fieldOf("until").forGetter(HeldUntil::until),
                SpinnerSetting.CODEC.fieldOf("setting").forGetter(HeldUntil::setting),
            ).apply(instance, ::HeldUntil)
        }
    }
}

/**
 * A spinner: a spider of hoops, which catches a ball from the track ending at one of its [entries], carries it round and throws
 * it through the air onto the track begun at one of its [exits], both by heading. It is set as [setting] now, and held those
 * [earlier] until each changed, oldest first, so a ball's run worked out across a change comes out alike anywhere.
 */
data class Spinner(
    val setting: SpinnerSetting = SpinnerSetting(),
    val earlier: List<HeldUntil> = emptyList(),
    val exits: Map<Int, BlockPos> = emptyMap(),
    val entries: Map<Int, BlockPos> = emptyMap(),
) {
    fun settingAt(time: Long): SpinnerSetting = earlier.firstOrNull { time < it.until }?.setting ?: setting

    fun setAt(next: SpinnerSetting, time: Long): Spinner =
        copy(setting = next, earlier = (earlier + HeldUntil(time, setting)).filter { it.until > time - RecentChanges.REMEMBERED_FOR })
}

private data class SpinnerExit(val heading: Int, val anchor: BlockPos) {
    companion object {
        val CODEC: Codec<SpinnerExit> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.INT.fieldOf("heading").forGetter(SpinnerExit::heading),
                BlockPos.CODEC.fieldOf("anchor").forGetter(SpinnerExit::anchor),
            ).apply(instance, ::SpinnerExit)
        }
    }
}

private data class SpinnerAt(val anchor: BlockPos, val spinner: Spinner) {
    companion object {
        val CODEC: Codec<SpinnerAt> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.fieldOf("anchor").forGetter(SpinnerAt::anchor),
                SpinnerSetting.CODEC.optionalFieldOf("setting", SpinnerSetting()).forGetter { it.spinner.setting },
                HeldUntil.CODEC.listOf().optionalFieldOf("earlier", emptyList()).forGetter { it.spinner.earlier },
                SpinnerExit.CODEC.listOf().optionalFieldOf("exits", emptyList()).forGetter { at -> at.spinner.exits.map { (heading, anchor) -> SpinnerExit(heading, anchor) } },
                SpinnerExit.CODEC.listOf().optionalFieldOf("entries", emptyList()).forGetter { at -> at.spinner.entries.map { (heading, anchor) -> SpinnerExit(heading, anchor) } },
            ).apply(instance) { anchor, setting, earlier, exits, entries ->
                fun byHeading(attached: List<SpinnerExit>) = attached.filter { it.heading in 0..<TrackNetwork.SPINNER_HEADINGS }.associate { it.heading to it.anchor }
                val heading = setting.exit.takeIf { it in 0..<TrackNetwork.SPINNER_HEADINGS } ?: 0
                SpinnerAt(anchor, Spinner(setting.copy(exit = heading), earlier, byHeading(exits), byHeading(entries)))
            }
        }
    }
}

private data class DetectorAt(val cell: BlockPos, val spanned: List<BlockPos>) {
    companion object {
        val CODEC: Codec<DetectorAt> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.fieldOf("cell").forGetter(DetectorAt::cell),
                BlockPos.CODEC.listOf().fieldOf("span").forGetter(DetectorAt::spanned),
            ).apply(instance, ::DetectorAt)
        }
    }
}

private data class SwitchAt(val anchor: BlockPos, val setting: SwitchSetting) {
    companion object {
        val CODEC: Codec<SwitchAt> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.fieldOf("anchor").forGetter(SwitchAt::anchor),
                SwitchSetting.CODEC.fieldOf("setting").forGetter(SwitchAt::setting),
            ).apply(instance, ::SwitchAt)
        }
    }
}

/** What the dock at [anchor] says of itself as a stop, as it is saved. */
private data class StopAt(val anchor: BlockPos, val stop: StopSettings) {
    companion object {
        val CODEC: Codec<StopAt> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.fieldOf("anchor").forGetter(StopAt::anchor),
                StopSettings.CODEC.fieldOf("stop").forGetter(StopAt::stop),
            ).apply(instance, ::StopAt)
        }
    }
}

/** The anchor at [anchor] bounding a car's orientation, locked on [locksOn], as it is saved. */
private data class OrientationBoundaryAt(val anchor: BlockPos, val locksOn: Side) {
    companion object {
        val CODEC: Codec<OrientationBoundaryAt> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.fieldOf("anchor").forGetter(OrientationBoundaryAt::anchor),
                Side.CODEC.fieldOf("locks_on").forGetter(OrientationBoundaryAt::locksOn),
            ).apply(instance, ::OrientationBoundaryAt)
        }
    }
}

/** The turntable pivoting about [pivot], as it is saved. */
private data class TurntableAt(val pivot: BlockPos, val turntable: Turntable) {
    companion object {
        val CODEC: Codec<TurntableAt> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.fieldOf("pivot").forGetter(TurntableAt::pivot),
                Turntable.CODEC.fieldOf("turntable").forGetter(TurntableAt::turntable),
            ).apply(instance, ::TurntableAt)
        }
    }
}

/** How the anchor at [anchor] was turned, as it is saved. */
private data class TurnAt(val anchor: BlockPos, val turn: AnchorTurn) {
    companion object {
        val CODEC: Codec<TurnAt> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.fieldOf("anchor").forGetter(TurnAt::anchor),
                AnchorTurn.CODEC.fieldOf("turn").forGetter(TurnAt::turn),
            ).apply(instance, ::TurnAt)
        }
    }
}
