package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.ball.BallRolling
import co.voik.agesandtheart.locomotion.track.AnchorTurn
import co.voik.agesandtheart.locomotion.track.Booster
import co.voik.agesandtheart.locomotion.track.SpinnerSetting
import co.voik.agesandtheart.locomotion.track.Leaving
import co.voik.agesandtheart.locomotion.track.Side
import co.voik.agesandtheart.locomotion.track.LinkRefusal
import co.voik.agesandtheart.locomotion.track.StopSettings
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import co.voik.agesandtheart.locomotion.track.TurntableRefusal
import co.voik.agesandtheart.locomotion.track.TurntablePart
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.RailSupport
import com.mojang.serialization.Codec
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.util.datafix.DataFixTypes
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.world.level.saveddata.SavedDataType
import net.minecraft.world.phys.Vec3

/** The track in a level, saved with it. Every change to it moves the cars on it to follow. */
class Tracks private constructor(network: TrackNetwork) : SavedData() {

    var network: TrackNetwork = network
        private set

    /** Raised by every change clients have to hear of. */
    var revision = 0
        private set

    fun addAnchor(anchor: BlockPos, level: ServerLevel) {
        if (anchor !in network.anchors) change(network.withAnchor(anchor), level)
    }

    fun removeAnchor(anchor: BlockPos, level: ServerLevel) {
        if (anchor in network.anchors) change(network.withoutAnchor(anchor), level)
    }

    fun removeSpan(link: Link, level: ServerLevel) {
        if (link in network.links) change(network.withoutSpan(link), level)
    }

    fun turn(anchor: BlockPos, turn: AnchorTurn, level: ServerLevel) {
        val isAChange = anchor in network.anchors && network.turnOf(anchor) != turn
        if (isAChange) change(network.withTurn(anchor, turn), level)
    }

    /** Keeps what the dock at [anchor] says of itself as a stop; [Docks.setStop] is what a change to a dock goes through. */
    fun setStop(anchor: BlockPos, stop: StopSettings, level: ServerLevel) {
        val isAChange = anchor in network.anchors && network.stops[anchor] != stop
        if (isAChange) change(network.withStop(anchor, stop), level)
    }

    /** Has the anchor at [anchor] lock a car's orientation on [locksOn] and unlock it on the other side, or neither where that is null. */
    fun setOrientationBoundary(anchor: BlockPos, locksOn: Side?, level: ServerLevel) {
        val isAChange = anchor in network.anchors && !network.isATurntable(anchor) && network.orientationBoundaryAt(anchor) != locksOn
        if (isAChange) change(network.withOrientationBoundary(anchor, locksOn), level)
    }

    /** Makes the anchor at [anchor] a holding dock, where it was not one. */
    fun addHoldingDock(anchor: BlockPos, level: ServerLevel) {
        val isAChange = anchor in network.anchors && !network.isAHoldingDock(anchor)
        if (isAChange) change(network.withHoldingDock(anchor), level)
    }

    /** Makes the anchor at [anchor] a dismount station, where it was not one. */
    fun addDismountStation(anchor: BlockPos, level: ServerLevel) {
        val isAChange = anchor in network.anchors && !network.isADismountStation(anchor)
        if (isAChange) change(network.withDismountStation(anchor), level)
    }

    /** Makes the anchor at [anchor] a catch cone, where it was not one. */
    fun addCatchCone(anchor: BlockPos, level: ServerLevel) {
        val isAChange = anchor in network.anchors && !network.isACatchCone(anchor)
        if (isAChange) change(network.withCatchCone(anchor), level)
    }

    /** Forgets the catch cone at [anchor], which is an anchor of another kind now. */
    fun removeCatchCone(anchor: BlockPos, level: ServerLevel) {
        if (network.isACatchCone(anchor)) change(network.withoutCatchCone(anchor), level)
    }

    /** Records the booster just placed in [cell]. */
    fun addBooster(cell: BlockPos, booster: Booster, level: ServerLevel) {
        change(network.withBooster(cell, booster), level)
    }

    /** Forgets the booster that was in [cell]. */
    fun removeBooster(cell: BlockPos, level: ServerLevel) {
        if (cell in network.boosters) change(network.withoutBooster(cell), level)
    }

    /** Powers the booster in [cell] or not, from now: a ball already over it is worked out again only from where it came onto it. */
    fun powerBooster(cell: BlockPos, isPowered: Boolean, level: ServerLevel) {
        val powered = network.withBoosterPowered(cell, isPowered, level.gameTime)
        if (powered !== network) change(powered, level)
    }

    /** Sets each booster in [percents] to its percentage there, from now, as [powerBooster] powers one. */
    fun setBoosterStrengths(percents: Map<BlockPos, Int>, level: ServerLevel) {
        val set = network.withBoosterStrengths(percents, level.gameTime)
        if (set !== network) change(set, level)
    }

    fun addSpinner(anchor: BlockPos, level: ServerLevel) {
        val isAChange = anchor in network.anchors && network.spinnerAt(anchor) == null
        if (isAChange) change(network.withSpinner(anchor), level)
    }

    /** Forgets the spinner at [anchor], which is an anchor of another kind now; its exits stay, as anchors. */
    fun removeSpinner(anchor: BlockPos, level: ServerLevel) {
        if (network.spinnerAt(anchor) != null) change(network.withoutSpinner(anchor), level)
    }

    /** Attaches the anchor at [end] to the spinner or switch it is a free place about, a switch's section laid at [gauge]. */
    fun attachAt(end: DeckEnd, gauge: Gauge, level: ServerLevel) {
        if (end in DeckEnds.freeIn(network)) change(DeckEnds.networkWith(network, end, gauge), level)
    }

    /**
     * Sets the spinner at [pivot] as [setting], from now: a ball it has caught already is thrown as it was set then, and one
     * yet to come to it as it is set now ([BallRolling.Replay]).
     */
    fun setSpinner(pivot: BlockPos, setting: SpinnerSetting, level: ServerLevel) {
        val set = network.withSpinnerSet(pivot, setting, level.gameTime)
        if (set === network) return
        change(set, level)
        level.playSound(null, pivot, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, SWITCH_VOLUME, SWITCH_PITCH)
    }

    /** Makes gravity track [link] [gauge] instead, open or closed; false where it cannot be. */
    fun regauge(link: Link, gauge: Gauge, level: ServerLevel): Boolean {
        val regauged = network.withSpanRegauged(link, gauge)
        if (regauged === network) return false
        change(regauged, level)
        val middle = regauged.spanTrackOf(regauged.links.first { it.spanned == link.spanned }).let { it.pointAt(it.length / 2) }
        level.playSound(null, middle.x, middle.y, middle.z, SoundEvents.CHAIN_PLACE, SoundSource.BLOCKS, 1.0f, 1.0f)
        return true
    }

    /** Records the detector just placed in [cell], beneath the span between [spanned]. */
    fun addDetector(cell: BlockPos, spanned: Set<BlockPos>, level: ServerLevel) {
        change(network.withDetector(cell, spanned), level)
    }

    /** Forgets the detector that was in [cell]. */
    fun removeDetector(cell: BlockPos, level: ServerLevel) {
        if (cell in network.detectors) change(network.withoutDetector(cell), level)
    }

    /** Makes the anchor at [anchor] a switch, set to its left branch. */
    fun addSwitch(anchor: BlockPos, level: ServerLevel) {
        val isAChange = anchor in network.anchors && network.switchAt(anchor) == null
        if (isAChange) change(network.withSwitch(anchor), level)
    }

    /** Forgets the switch at [anchor], which is an anchor of another kind now. */
    fun removeSwitch(anchor: BlockPos, level: ServerLevel) {
        if (network.switchAt(anchor) != null) change(network.withoutSwitch(anchor), level)
    }

    /**
     * Throws the switch at [anchor] over to its other branch, from now: a ball already past it keeps the way it took, and one
     * yet to come to it takes the new way ([BallRolling.Replay]).
     */
    fun throwSwitch(anchor: BlockPos, level: ServerLevel) {
        if (network.switchAt(anchor) == null) return
        change(network.withSwitchThrown(anchor, level.gameTime), level)
        level.playSound(null, anchor, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, SWITCH_VOLUME, SWITCH_PITCH)
    }

    /** Forgets the dismount station at [anchor], which is an anchor of another kind now. */
    fun removeDismountStation(anchor: BlockPos, level: ServerLevel) {
        if (network.isADismountStation(anchor)) change(network.withoutDismountStation(anchor), level)
    }

    /** Forgets the holding dock at [anchor], which is an anchor of another kind now. */
    fun removeHoldingDock(anchor: BlockPos, level: ServerLevel) {
        if (network.isAHoldingDock(anchor)) change(network.withoutHoldingDock(anchor), level)
    }

    /** Forgets the dock at [anchor], which is an anchor of another kind now. */
    fun removeStop(anchor: BlockPos, level: ServerLevel) {
        if (network.isADock(anchor)) change(network.withoutStop(anchor), level)
    }

    /**
     * Learns of the dock at [anchor], saying [stop] of itself, where the track did not know it: a dock kept before every dock
     * was, met as its chunk loads. Nothing about the track's shape changes, so no car need follow it.
     */
    fun learnOfDock(anchor: BlockPos, stop: StopSettings) {
        val isUnknown = anchor in network.anchors && !network.isADock(anchor)
        if (!isUnknown) return
        network = network.withStop(anchor, stop)
        revision++
        setDirty()
    }

    /** Docks and holding docks met as the blocks of their own they once were, to be made anchors of those kinds. */
    private val oldStops = mutableSetOf<BlockPos>()

    fun metOldStop(at: BlockPos) {
        oldStops += at.immutable()
    }

    /** Makes each old stop met the anchor it stands for, which the track knows it as already; one not loaded yet waits. */
    fun renewOldStops(level: ServerLevel) {
        val loaded = oldStops.filter(level::isLoaded)
        oldStops -= loaded.toSet()
        for (at in loaded) {
            val state = level.getBlockState(at)
            val old = state.block as? OldStopBlock ?: continue
            level.setBlock(at, old.renewed(state), Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE)
        }
    }

    /** Why no turntable can be placed over the anchor at [pivot]; null where one can. */
    fun turntableRefusal(pivot: BlockPos): TurntableRefusal? =
        (network.withTurntablePlaced(pivot) as? TrackNetwork.Result.Refused)?.why

    /** Places a turntable over the anchor at [pivot], carried from above where [isSuspended], where one can be; false where it cannot. */
    fun placeTurntable(pivot: BlockPos, isSuspended: Boolean, level: ServerLevel): Boolean {
        val placed = network.withTurntablePlaced(pivot, isSuspended) as? TrackNetwork.Result.Done ?: return false
        change(placed.value, level)
        return true
    }

    /** Attaches the new anchor at [anchor] to the turntable at [pivot]'s deck toward [heading]. */
    fun attachToDeck(pivot: BlockPos, heading: Int, anchor: BlockPos, level: ServerLevel) {
        if (heading in network.freeHeadingsOf(pivot)) change(network.withDeckEnd(pivot, heading, anchor), level)
    }

    /**
     * Leaves the turntable at [pivot]'s deck lying along [heading]. Its track keeps its shape, so no car need follow it;
     * clients hear of it, to swing the deck round.
     */
    fun turnDeck(pivot: BlockPos, heading: Int) {
        val turntable = network.turntableAt(pivot) ?: return
        val isAChange = Math.floorMod(turntable.heading - heading, TrackNetwork.HEADINGS / 2) != 0
        if (!isAChange) return
        network = network.withDeckTurned(pivot, heading)
        revision++
        setDirty()
    }

    /** Draws the turntable at [pivot]'s [part] in [block]'s texture, or its own where null. */
    fun setTurntableLook(pivot: BlockPos, part: TurntablePart, block: Block?) {
        if (network.turntableAt(pivot)?.lookOf(part) == block) return
        network = network.withTurntableLook(pivot, part, block)
        revision++
        setDirty()
    }

    /** Draws [link] in [block]'s texture, or its own where null. */
    /** Makes [link] one-way toward the anchor [toward], or runs it either way again where null. */
    fun setOneWay(link: Link, toward: BlockPos?) {
        if (network.oneWayTowardOf(link) == toward) return
        network = network.withOneWay(link, toward)
        revision++
        setDirty()
    }

    fun setSpanLook(link: Link, block: Block?) {
        if (network.lookOf(link) == block) return
        network = network.withSpanLook(link, block)
        revision++
        setDirty()
    }

    /** Keeps the support put in [cell], gripping a span; it is let go of with the span, and popped off. */
    fun addSupport(cell: BlockPos, support: RailSupport) {
        if (network.supports[cell] == support) return
        network = network.withSupport(cell, support)
        revision++
        setDirty()
    }

    /** Draws the support in [cell] in [block]'s texture, or its own where null; its block draws nothing while it has a look. */
    fun setSupportLook(cell: BlockPos, block: Block?, level: ServerLevel) {
        val support = network.supports[cell] ?: return
        if (support.look == block) return
        network = network.withSupportLook(cell, block)
        revision++
        setDirty()
        val state = level.getBlockState(cell)
        if (state.block is RailSupportBlock) level.setBlock(cell, state.setValue(RailSupportBlock.LOOKED, block != null), Block.UPDATE_CLIENTS)
    }

    /** Forgets the support in [cell], which is gone. */
    fun removeSupport(cell: BlockPos) {
        if (cell !in network.supports) return
        network = network.withoutSupport(cell)
        revision++
        setDirty()
    }

    /** Holds the anchor at [anchor] aimed along [aim], on any axis it is not turned on. */
    fun holdAim(anchor: BlockPos, aim: Vec3, level: ServerLevel) = change(network.withAimHeld(anchor, aim), level)

    /**
     * Lays a span from [from] to [to] with rails at [gauge], or says why it cannot be laid; the track already at either
     * keeping its shape where [holdsLaidTrack] but at [lettingGoOf], leaving [from] as [leaving] says, and [isToNew] where [to]
     * was placed for it.
     */
    fun link(
        from: BlockPos,
        to: BlockPos,
        gauge: Gauge,
        level: ServerLevel,
        longest: Double = TrackNetwork.MAX_SPAN,
        holdsLaidTrack: Boolean = true,
        leaving: Leaving = Leaving.TOWARD,
        lettingGoOf: Set<BlockPos> = emptySet(),
        isToNew: Boolean = false,
    ): LinkRefusal? = when (val linked = network.linked(from, to, gauge, longest, holdsLaidTrack, leaving, lettingGoOf, isToNew)) {
        is TrackNetwork.Result.Done -> {
            change(linked.value, level)
            null
        }
        is TrackNetwork.Result.Refused -> linked.why
    }

    /** Lays a transfer from the end of track at [from] to the end at [to], or says why it cannot be laid. */
    fun transfer(from: BlockPos, to: BlockPos, level: ServerLevel): LinkRefusal? = when (val joined = network.transferred(from, to)) {
        is TrackNetwork.Result.Done -> {
            change(joined.value, level)
            null
        }
        is TrackNetwork.Result.Refused -> joined.why
    }

    private fun change(changed: TrackNetwork, level: ServerLevel) {
        val before = network
        network = changed
        revision++
        setDirty()
        RailLines.of(level).followTrack(network, level, changed.anchorsChangedFrom(before))
        popSupportsLetGo(before, level)
    }

    /** Breaks the supports that were kept [before] and are not now, their span gone or moved off them, where they are loaded. */
    private fun popSupportsLetGo(before: TrackNetwork, level: ServerLevel) {
        val letGo = before.supports.keys - network.supports.keys
        for (cell in letGo) {
            val isASupportThere = level.isLoaded(cell) && level.getBlockState(cell).block is RailSupportBlock
            if (isASupportThere) level.destroyBlock(cell, true)
        }
    }

    companion object {
        private val CODEC: Codec<Tracks> = TrackNetwork.CODEC.xmap(::Tracks, Tracks::network)

        private const val SWITCH_VOLUME = 0.6f
        private const val SWITCH_PITCH = 0.9f

        private val TYPE: SavedDataType<Tracks> =
            SavedDataType(Locomotion.id("tracks"), { Tracks(TrackNetwork.EMPTY) }, CODEC, DataFixTypes.LEVEL)

        fun of(level: ServerLevel): Tracks = level.dataStorage.computeIfAbsent(TYPE)
    }
}
