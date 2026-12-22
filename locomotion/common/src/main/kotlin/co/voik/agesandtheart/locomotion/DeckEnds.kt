package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.Aim
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/** What a free place for track about a turntable or spinner is: a deck's end, or where a spinner throws to or catches from. */
enum class DeckEndKind { DECK, SPINNER_EXIT, SPINNER_ENTRY }

/**
 * The end of the turntable at [pivot]'s deck turned toward [heading], or a spinner's exit or entry there as [kind] says, at
 * [at], with no track attached: the [anchor] it would take.
 */
data class DeckEnd(val pivot: BlockPos, val heading: Int, val at: Vec3, val kind: DeckEndKind = DeckEndKind.DECK) {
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
    /** [network] with the anchor [end] would take, attached there. */
    fun networkWith(network: TrackNetwork, end: DeckEnd): TrackNetwork = when (end.kind) {
        DeckEndKind.DECK -> network.withDeckEnd(end.pivot, end.heading, end.anchor)
        DeckEndKind.SPINNER_EXIT -> network.withSpinnerExit(end.pivot, end.heading, end.anchor)
        DeckEndKind.SPINNER_ENTRY -> network.withSpinnerEntry(end.pivot, end.heading, end.anchor)
    }

    /** Every deck end with no track attached, of the turntables in [network], and every spinner's free exit and entry. */
    fun freeIn(network: TrackNetwork): List<DeckEnd> {
        val deckEnds = network.turntables.keys.flatMap { pivot ->
            network.freeHeadingsOf(pivot).mapNotNull { heading -> network.deckEndOf(pivot, heading)?.let { DeckEnd(pivot, heading, it) } }
        }
        val spinnerExits = network.spinners.keys.flatMap { pivot ->
            network.freeSpinnerExitsOf(pivot).map { heading -> DeckEnd(pivot, heading, network.spinnerExitAt(pivot, heading), DeckEndKind.SPINNER_EXIT) }
        }
        val spinnerEntries = network.spinners.keys.flatMap { pivot ->
            network.freeSpinnerEntriesOf(pivot).map { heading -> DeckEnd(pivot, heading, network.spinnerEntryAt(pivot, heading), DeckEndKind.SPINNER_ENTRY) }
        }
        return deckEnds + spinnerExits + spinnerEntries
    }

    /** The free deck end [aim] meets first, nearer than a block it reached [reachedABlockAt] away, if any. */
    fun aimed(aim: Aim, network: TrackNetwork, reachedABlockAt: Double?): DeckEnd? {
        val nearerThan = reachedABlockAt ?: aim.reach
        return freeIn(network)
            .mapNotNull { end -> end.marker.clip(aim.eye, aim.end).orElse(null)?.let { end to it.distanceTo(aim.eye) } }
            .filter { (_, distance) -> distance <= nearerThan }
            .minByOrNull { (_, distance) -> distance }
            ?.first
    }
}
