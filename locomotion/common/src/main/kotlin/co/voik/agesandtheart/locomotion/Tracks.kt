package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.track.AnchorTurn
import co.voik.agesandtheart.locomotion.track.Leaving
import co.voik.agesandtheart.locomotion.track.LinkRefusal
import co.voik.agesandtheart.locomotion.track.StopSettings
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import co.voik.agesandtheart.locomotion.track.Gauge
import com.mojang.serialization.Codec
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.datafix.DataFixTypes
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.world.level.saveddata.SavedDataType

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

    fun turn(anchor: BlockPos, turn: AnchorTurn, level: ServerLevel) {
        val isAChange = anchor in network.anchors && network.turnOf(anchor) != turn
        if (isAChange) change(network.withTurn(anchor, turn), level)
    }

    /** Keeps what the dock at [anchor] says of itself as a stop; [Docks.setStop] is what a change to a dock goes through. */
    fun setStop(anchor: BlockPos, stop: StopSettings, level: ServerLevel) {
        val isAChange = anchor in network.anchors && network.stops[anchor] != stop
        if (isAChange) change(network.withStop(anchor, stop), level)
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

    /** Gives the hub at [anchor] a turntable, or takes it away. */
    fun setTurntable(anchor: BlockPos, hasOne: Boolean, level: ServerLevel) {
        val isAChange = network.isAHub(anchor) && network.hasATurntable(anchor) != hasOne
        if (isAChange) change(network.withTurntable(anchor, hasOne), level)
    }

    /** Makes the anchor at [anchor] a hub, or no longer one. */
    fun setHub(anchor: BlockPos, isAHub: Boolean, level: ServerLevel) {
        val isAChange = anchor in network.anchors && network.isAHub(anchor) != isAHub
        if (isAChange) change(network.withHub(anchor, isAHub), level)
    }

    /**
     * Lays a span from [from] to [to] with rails at [gauge], or says why it cannot be laid; the track already at either
     * keeping its shape where [holdsLaidTrack], and leaving [from] as [leaving] says.
     */
    fun link(
        from: BlockPos,
        to: BlockPos,
        gauge: Gauge,
        level: ServerLevel,
        longest: Double = TrackNetwork.MAX_SPAN,
        holdsLaidTrack: Boolean = true,
        leaving: Leaving = Leaving.TOWARD,
    ): LinkRefusal? = when (val linked = network.linked(from, to, gauge, longest, holdsLaidTrack, leaving)) {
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
        network = changed
        revision++
        setDirty()
        RailLines.of(level).followTrack(network, level)
    }

    companion object {
        private val CODEC: Codec<Tracks> = TrackNetwork.CODEC.xmap(::Tracks, Tracks::network)

        private val TYPE: SavedDataType<Tracks> =
            SavedDataType(Locomotion.id("tracks"), { Tracks(TrackNetwork.EMPTY) }, CODEC, DataFixTypes.LEVEL)

        fun of(level: ServerLevel): Tracks = level.dataStorage.computeIfAbsent(TYPE)
    }
}
