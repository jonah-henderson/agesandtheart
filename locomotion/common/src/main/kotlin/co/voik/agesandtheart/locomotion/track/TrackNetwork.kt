package co.voik.agesandtheart.locomotion.track

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import kotlin.math.abs
import net.minecraft.core.BlockPos
import net.minecraft.util.StringRepresentable
import net.minecraft.world.phys.Vec3
import java.util.Optional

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
    HUB_WAY_TAKEN("hub_way_taken"),
    NOT_A_TRACK_END("not_a_track_end"),
    TRANSFER_TOO_FAR("transfer_too_far"),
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
 * or, at the end of a span from an anchor holding its aim, on round the arc that span begins. A hub's spans leave it like a
 * star instead, each straight out toward its own heading ([headingFromHub]). Every dock is among its [stops], every hub
 * among its [hubs], and every hub with a turntable among its [turntables] too.
 */
class TrackNetwork(
    val anchors: Set<BlockPos>,
    val links: List<Link>,
    val turns: Map<BlockPos, AnchorTurn> = emptyMap(),
    val transfers: List<Transfer> = emptyList(),
    val stops: Map<BlockPos, StopSettings> = emptyMap(),
    val heldAims: Map<BlockPos, Vec3> = emptyMap(),
    val hubs: Set<BlockPos> = emptySet(),
    val turntables: Set<BlockPos> = emptySet(),
) {
    private fun with(
        anchors: Set<BlockPos> = this.anchors,
        links: List<Link> = this.links,
        turns: Map<BlockPos, AnchorTurn> = this.turns,
        transfers: List<Transfer> = this.transfers,
        stops: Map<BlockPos, StopSettings> = this.stops,
        heldAims: Map<BlockPos, Vec3> = this.heldAims,
        hubs: Set<BlockPos> = this.hubs,
        turntables: Set<BlockPos> = this.turntables,
    ) = TrackNetwork(anchors, links, turns, transfers, stops, heldAims, hubs, turntables)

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
        hubs = hubs - anchor,
        turntables = turntables - anchor,
    )

    /** What the dock at [anchor] says of itself as a stop, kept here so it is read without loading the dock. */
    fun stopAt(anchor: BlockPos): StopSettings = stops[anchor] ?: StopSettings.PLAIN

    /** The name the dock at [anchor] has been given, if any. */
    fun nameOf(anchor: BlockPos): String? = stops[anchor]?.name

    /** Whether the anchor at [anchor] is a dock. */
    fun isADock(anchor: BlockPos): Boolean = anchor in stops

    /** Whether the anchor at [anchor] is a hub. */
    fun isAHub(anchor: BlockPos): Boolean = anchor in hubs

    fun withStop(anchor: BlockPos, stop: StopSettings): TrackNetwork = with(stops = stops + (anchor to stop))

    fun withoutStop(anchor: BlockPos): TrackNetwork = with(stops = stops - anchor)

    /** Whether the anchor at [anchor] is a hub with a turntable, which turns any car to leave by any span. */
    fun hasATurntable(anchor: BlockPos): Boolean = anchor in turntables

    fun withHub(anchor: BlockPos, isAHub: Boolean): TrackNetwork =
        if (isAHub) with(hubs = hubs + anchor) else with(hubs = hubs - anchor, turntables = turntables - anchor)

    fun withTurntable(anchor: BlockPos, hasOne: Boolean): TrackNetwork =
        with(turntables = if (hasOne && isAHub(anchor)) turntables + anchor else turntables - anchor)

    fun turnOf(anchor: BlockPos): AnchorTurn = turns[anchor] ?: AnchorTurn.NONE

    fun withTurn(anchor: BlockPos, turn: AnchorTurn): TrackNetwork =
        with(turns = if (turn.isNone) turns - anchor else turns + (anchor to turn))

    /**
     * The network with a span from [from] to [to] laid whatever would refuse it, and that span. Where [holdsLaidTrack], each
     * end that has track already holds the aim it has, so its track keeps its shape. It leaves [from] as [leaving] says.
     */
    fun withLink(
        from: BlockPos,
        to: BlockPos,
        gauge: Gauge,
        holdsLaidTrack: Boolean = true,
        leaving: Leaving = Leaving.TOWARD,
    ): Pair<TrackNetwork, Link> {
        val holding = if (holdsLaidTrack) withAimsHeldAt(listOf(from, to)) else this
        val link = Link(End(from, holding.sideLeftBy(from, pointOf(to), leaving)), End(to, holding.sideToward(to, pointOf(from))), gauge)
        return holding.with(links = links + link) to link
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
     * hub has none.
     */
    private fun freeSideOf(anchor: BlockPos): Side? {
        if (isAHub(anchor)) return null
        val isFrontFree = linksAt(End(anchor, Side.FRONT)).isEmpty()
        val isBackFree = linksAt(End(anchor, Side.BACK)).isEmpty()
        return when {
            isFrontFree && !isBackFree -> Side.FRONT
            isBackFree && !isFrontFree -> Side.BACK
            else -> null
        }
    }

    /** [from] and [to], each the end of a run of track, joined by a transfer, or why they cannot be. */
    fun transferred(from: BlockPos, to: BlockPos): Result<TrackNetwork, LinkRefusal> {
        val fromSide = freeSideOf(from)
        val toSide = freeSideOf(to)
        val isTooFar = pointOf(from).distanceTo(pointOf(to)) > MAX_TRANSFER
        val isTransferredAlready = transferAt(from) != null || transferAt(to) != null
        val refusal = when {
            from !in anchors || to !in anchors -> LinkRefusal.NOT_AN_ANCHOR
            from == to -> LinkRefusal.SAME_ANCHOR
            fromSide == null || toSide == null || isTransferredAlready -> LinkRefusal.NOT_A_TRACK_END
            isTooFar -> LinkRefusal.TRANSFER_TOO_FAR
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
    ): Result<TrackNetwork, LinkRefusal> {
        val isTooFar = from.distSqr(to) > longest * longest
        val isLinkedAlready = linksAt(from).any { it.touches(to) }
        val (laid, link) = withLink(from, to, gauge, holdsLaidTrack, leaving)
        fun isTakenByATransfer(end: End) = transfers.any { it.from == end || it.to == end }
        fun isFullAt(end: End) = !isAHub(end.anchor) && (linksAt(end).size >= SPANS_A_SIDE || isTakenByATransfer(end))
        fun isAWayTakenAt(end: End): Boolean {
            if (!isAHub(end.anchor)) return false
            val heading = laid.outwardOf(link, end.anchor)
            return linksAt(end.anchor).any { laid.outwardOf(it, end.anchor).distanceToSqr(heading) < SAME_HEADING }
        }
        val sideIsFull = isFullAt(link.from) || isFullAt(link.to)
        val hubWayIsTaken = isAWayTakenAt(link.from) || isAWayTakenAt(link.to)
        val refusal = when {
            from !in anchors || to !in anchors -> LinkRefusal.NOT_AN_ANCHOR
            from == to -> LinkRefusal.SAME_ANCHOR
            isLinkedAlready -> LinkRefusal.ALREADY_LINKED
            isTooFar -> LinkRefusal.TOO_FAR
            sideIsFull -> LinkRefusal.SIDE_FULL
            hubWayIsTaken -> LinkRefusal.HUB_WAY_TAKEN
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

    /** The way [link] leaves [anchor]: through its end there, or, at a hub, straight out toward its own heading. */
    fun outwardOf(link: Link, anchor: BlockPos): Vec3 =
        if (isAHub(anchor)) headingFromHub(anchor, link.endAcrossFrom(anchor).anchor) else outwardAt(link.endAt(anchor))

    /**
     * The heading a span from the hub at [hub] to [toward] leaves it by: straight up or down where it climbs more than it runs
     * across, and otherwise the nearest of the eight ways about it, level.
     */
    fun headingFromHub(hub: BlockPos, toward: BlockPos): Vec3 {
        val apart = pointOf(toward).subtract(pointOf(hub))
        val across = Math.hypot(apart.x, apart.z)
        if (abs(apart.y) > across) return Vec3(0.0, Math.signum(apart.y), 0.0)
        val eighths = Math.round(Math.atan2(apart.z, apart.x) / EIGHTH_OF_A_TURN)
        val angle = eighths * EIGHTH_OF_A_TURN
        return Vec3(Math.cos(angle), 0.0, Math.sin(angle))
    }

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

    /** The side of [anchor] that faces [point]: the front of one with no spans yet, which then aims that way. */
    private fun sideToward(anchor: BlockPos, point: Vec3): Side {
        if (linksAt(anchor).isEmpty() || isAHub(anchor)) return Side.FRONT
        val isAhead = aimOf(anchor).dot(point.subtract(pointOf(anchor))) >= 0
        return if (isAhead) Side.FRONT else Side.BACK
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
     * [anchor] until an anchor with a junction, track built another way, or its own beginning.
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
    fun trackOf(chain: Chain): Track {
        val points = chain.anchors.mapIndexed { index, anchor ->
            val isLast = index == chain.anchors.lastIndex
            val neighbour = if (isLast) chain.anchors[index - 1] else chain.anchors[index + 1]
            val link = linksAt(anchor).first { it.touches(neighbour) }
            val toNeighbour = outwardOf(link, anchor)
            pointAt(anchor, if (isLast) toNeighbour.reverse() else toNeighbour)
        }
        return Track(points)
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

        /** An eighth of a turn, in radians: the step between a hub's level headings. */
        private const val EIGHTH_OF_A_TURN = Math.PI / 4

        /** How near two headings are, squared, to be the same way out of a hub. */
        private const val SAME_HEADING = 1.0e-4

        /** How far apart two anchors may be linked, in blocks. */
        const val MAX_SPAN = 32.0

        /** How far apart the track at two anchors joined by a transfer may be, in blocks. */
        const val MAX_TRANSFER = 3.0

        private const val TOO_SHORT = 1.0e-6
        private val UNAIMED = Vec3(0.0, 0.0, 1.0)
        private val UPRIGHT = Vec3(0.0, 1.0, 0.0)

        val EMPTY = TrackNetwork(emptySet(), emptyList())

        private data class AimHeld(val anchor: BlockPos, val aim: Vec3)

        private val AIM_HELD_CODEC: Codec<AimHeld> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.fieldOf("anchor").forGetter(AimHeld::anchor),
                Vec3.CODEC.fieldOf("aim").forGetter(AimHeld::aim),
            ).apply(instance, ::AimHeld)
        }

        fun centreOf(anchor: BlockPos): Vec3 = Vec3.atCenterOf(anchor)

        val CODEC: Codec<TrackNetwork> = RecordCodecBuilder.create { instance ->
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
                BlockPos.CODEC.listOf().optionalFieldOf("hubs", emptyList()).forGetter { it.hubs.toList() },
                BlockPos.CODEC.listOf().optionalFieldOf("turntables", emptyList()).forGetter { it.turntables.toList() },
            ).apply(instance) { anchors, links, turns, transfers, stops, held, hubs, turntables ->
                TrackNetwork(
                    anchors.toSet(), links, turns.associate { it.anchor to it.turn }, transfers, stops.associate { it.anchor to it.stop },
                    held.associate { it.anchor to it.aim }, hubs.toSet(), turntables.toSet(),
                )
            }
        }
    }
}

/** The runs of track a car can reach across transfers, in the order it rides them, and which of them it started from. */
data class Legs(val chains: List<Chain>, val startedFrom: Int)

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
