package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.Aim
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.SpinnerPoint
import co.voik.agesandtheart.locomotion.track.SwitchWay
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/**
 * What a free place for track about a turntable, spinner or switch is: a deck's end; beneath a spinner's hoop, over it, or
 * out where it throws a ball; or the end of a switch's fixed section.
 */
enum class DeckEndKind { DECK, SPINNER_BELOW, SPINNER_ABOVE, SPINNER_OUTER, SWITCH_END }

/**
 * The end of the turntable at [pivot]'s deck turned toward [heading], a spinner's point toward it, or the end of a switch's
 * fixed section with [heading] its way's ordinal, as [kind] says, at [at], with no track attached: the [anchor] it would
 * take, and the way track runs from it, [outward].
 */
data class DeckEnd(val pivot: BlockPos, val heading: Int, val at: Vec3, val outward: Vec3, val kind: DeckEndKind = DeckEndKind.DECK) {
    val anchor: BlockPos get() = BlockPos.containing(at)

    /** What a player aims at to attach track here. */
    val marker: AABB get() = AABB(at, at).inflate(MARKER_HALF)

    companion object {
        const val MARKER_HALF = 0.35
    }
}

/**
 * Where track may be attached to a turntable's deck, or begun at a spinner's exit or ended at its entry, shown while track is
 * held, and which of them a player aims at.
 */
object DeckEnds {
    /** [network] with the anchor [end] would take, attached there, a switch's section laid at [gauge]. */
    fun networkWith(network: TrackNetwork, end: DeckEnd, gauge: Gauge): TrackNetwork = when (end.kind) {
        DeckEndKind.DECK -> network.withDeckEnd(end.pivot, end.heading, end.anchor)
        DeckEndKind.SPINNER_BELOW -> network.withSpinnerPoint(end.pivot, end.heading, SpinnerPoint.BELOW, end.anchor)
        DeckEndKind.SPINNER_ABOVE -> network.withSpinnerPoint(end.pivot, end.heading, SpinnerPoint.ABOVE, end.anchor)
        DeckEndKind.SPINNER_OUTER -> network.withSpinnerPoint(end.pivot, end.heading, SpinnerPoint.OUTER, end.anchor)
        DeckEndKind.SWITCH_END -> network.withSwitchEnd(end.pivot, SwitchWay.entries[end.heading], end.anchor, gauge)
    }

    private fun kindOf(point: SpinnerPoint): DeckEndKind = when (point) {
        SpinnerPoint.BELOW -> DeckEndKind.SPINNER_BELOW
        SpinnerPoint.ABOVE -> DeckEndKind.SPINNER_ABOVE
        SpinnerPoint.OUTER -> DeckEndKind.SPINNER_OUTER
    }

    /** Every deck end with no track attached, of the turntables in [network], every spinner's free points, and every switch's free ends. */
    fun freeIn(network: TrackNetwork): List<DeckEnd> {
        val deckEnds = network.turntables.keys.flatMap { pivot ->
            network.freeHeadingsOf(pivot).mapNotNull { heading ->
                network.deckEndOf(pivot, heading)?.let { DeckEnd(pivot, heading, it, TrackNetwork.headingOf(heading)) }
            }
        }
        val spinnerPoints = network.spinners.keys.flatMap { pivot ->
            network.freeSpinnerExitsOf(pivot).flatMap { heading ->
                SpinnerPoint.entries.map { point ->
                    DeckEnd(pivot, heading, network.spinnerPointAt(pivot, heading, point), network.spinnerPointAway(pivot, heading, point), kindOf(point))
                }
            }
        }
        val switchEnds = network.switches.keys.flatMap { switch ->
            network.freeSwitchWaysOf(switch).map { way ->
                val end = network.switchEndOf(switch, way)
                DeckEnd(switch, way.ordinal, end.at, end.away, DeckEndKind.SWITCH_END)
            }
        }
        return deckEnds + spinnerPoints + switchEnds
    }

    /** The free deck ends in [network] that track at [gauge] may be attached at: a switch's take only gravity track. */
    fun freeFor(network: TrackNetwork, gauge: Gauge): List<DeckEnd> =
        freeIn(network).filter { it.kind != DeckEndKind.SWITCH_END || gauge.isGravity }

    /** The free deck end for track at [gauge] [aim] meets first, nearer than a block it reached [reachedABlockAt] away, if any. */
    fun aimed(aim: Aim, network: TrackNetwork, reachedABlockAt: Double?, gauge: Gauge): DeckEnd? {
        val nearerThan = reachedABlockAt ?: aim.reach
        return freeFor(network, gauge)
            .mapNotNull { end -> end.marker.clip(aim.eye, aim.end).orElse(null)?.let { end to it.distanceTo(aim.eye) } }
            .filter { (_, distance) -> distance <= nearerThan }
            .minByOrNull { (_, distance) -> distance }
            ?.first
    }
}
