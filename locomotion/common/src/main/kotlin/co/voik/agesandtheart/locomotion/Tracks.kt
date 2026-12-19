package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.track.AnchorTurn
import co.voik.agesandtheart.locomotion.track.LinkRefusal
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import co.voik.agesandtheart.locomotion.track.TrackStyle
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

    /** Lays a span from [from] to [to] built as [style], or says why it cannot be laid. */
    fun link(
        from: BlockPos,
        to: BlockPos,
        style: TrackStyle,
        level: ServerLevel,
        longest: Double = TrackNetwork.MAX_SPAN,
    ): LinkRefusal? = when (val linked = network.linked(from, to, style, longest)) {
        is TrackNetwork.Result.Done -> {
            change(linked.value, level)
            null
        }
        is TrackNetwork.Result.Refused -> linked.why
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
