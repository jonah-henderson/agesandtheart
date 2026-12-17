package co.voik.agesandtheart.optics

import co.voik.agesandtheart.ChunkBlockIndex
import co.voik.agesandtheart.book.panel.PanelViews
import co.voik.agesandtheart.location
import co.voik.agesandtheart.platform.Services
import io.netty.buffer.ByteBuf
import java.util.WeakHashMap
import net.minecraft.core.BlockPos
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.chunk.ChunkAccess

/**
 * The light in every conduit somebody can see, told to them a chunk at a time as it changes, so that each is drawn lit
 * however far off the rest of its network is and whether or not that is loaded. A conduit in sight also keeps its line
 * worked ([LevelLight.ridden]), or one with nothing loaded at either end would stand still and look dark.
 *
 * Whoever watches a level on a linking panel is told of the chunks they were sent of it, as whoever stands in it is.
 *
 * Read and written on the server thread only.
 */
object SeenConduits {

    private val conduits = ChunkBlockIndex.matching { it.block is OpticalConduitBlock }

    /** Somebody seeing a chunk, by the panel they see it on or in person. */
    private data class Viewer(val player: ServerPlayer, val panel: Any?)

    /** What a chunk's conduits carried when last looked at, and what each viewer of it was last told, the very same list. */
    private class Told(var lit: List<LitConduits> = emptyList()) {
        val viewers = HashMap<Viewer, List<LitConduits>>()
    }

    private val told = WeakHashMap<ServerLevel, HashMap<Long, Told>>()

    fun stocked(level: ServerLevel, chunk: ChunkAccess) = conduits.stocked(level, chunk)

    fun emptied(level: ServerLevel, at: ChunkPos) {
        conduits.emptied(level, at)
        told[level]?.remove(ChunkPos.pack(at.x, at.z))
    }

    fun placed(level: ServerLevel, at: BlockPos) = conduits.arrived(level, at, Unit)

    /** Before [LevelLight.tick], which works the lines of what is seen. */
    fun tick(server: MinecraftServer) {
        if (!conduits.holdsAnything()) return
        val isFrozen = !server.tickRateManager().runsNormally()
        for (level in server.allLevels) {
            // A frozen level's clock may stand at any tick.
            if (isFrozen || level.gameTime % LOOKED_EVERY == 0L) tell(level)
        }
    }

    private fun tell(level: ServerLevel) {
        val toldHere = told.getOrPut(level) { HashMap() }
        for (packed in conduits.chunksIn(level)) {
            val chunk = ChunkPos(ChunkPos.getX(packed), ChunkPos.getZ(packed))
            val viewers = viewersOf(level, chunk)
            if (viewers.isEmpty()) {
                toldHere.remove(packed)
                continue
            }
            val here = toldHere.getOrPut(packed, ::Told)
            val lit = litAmong(level, conduits.valuesIn(level, chunk).keys)
            if (lit != here.lit) here.lit = lit
            here.viewers.keys.retainAll(viewers)
            for (viewer in viewers) {
                val lastTold = here.viewers.put(viewer, here.lit) ?: emptyList()
                if (lastTold === here.lit || (lastTold.isEmpty() && here.lit.isEmpty())) continue
                Services.NETWORK.sendToPlayer(viewer.player, SeenConduitsPayload(chunk, isOnAPanel = viewer.panel != null, here.lit))
            }
        }
    }

    private fun viewersOf(level: ServerLevel, chunk: ChunkPos): Set<Viewer> {
        val inPerson = level.chunkSource.chunkMap.getPlayers(chunk, false).map { Viewer(it, panel = null) }
        val onPanels = PanelViews.sentChunk(level, chunk).map { (player, panel) -> Viewer(player, panel) }
        return (inPerson + onPanels).toSet()
    }

    private fun litAmong(level: ServerLevel, conduits: Collection<BlockPos>): List<LitConduits> =
        LightNetworks.among(level, conduits).mapNotNull { (network, carried, ofIt) ->
            LevelLight.of(level).ridden(level, ofIt.first())
            carried?.let { LitConduits(network.id, it.colour.tint, BeamSegment.strengthOf(it), ofIt.toSet()) }
        }

    /** How often what the conduits in sight carry is looked at, in ticks: a divisor of how often [LevelLight] looks for lines. */
    private const val LOOKED_EVERY = 2L
}

/** The [conduits] of one network in one chunk, the [colour] of the light in them and how strong it is drawn ([BeamSegment.strength]). */
data class LitConduits(val network: Long, val colour: Int, val strength: Int, val conduits: Set<BlockPos>) {
    companion object {
        val STREAM_CODEC: StreamCodec<ByteBuf, LitConduits> = StreamCodec.composite(
            ByteBufCodecs.LONG, LitConduits::network,
            ByteBufCodecs.INT, LitConduits::colour,
            ByteBufCodecs.VAR_INT, LitConduits::strength,
            BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list()).map({ it.toSet() }, { it.toList() }), LitConduits::conduits,
            ::LitConduits,
        )
    }
}

/** Every conduit in [chunk] carrying light, in the level its player is in or the one [isOnAPanel] of theirs. */
data class SeenConduitsPayload(val chunk: ChunkPos, val isOnAPanel: Boolean, val lit: List<LitConduits>) : CustomPacketPayload {

    override fun type(): CustomPacketPayload.Type<SeenConduitsPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<SeenConduitsPayload> = CustomPacketPayload.Type("seen_conduits".location())

        val STREAM_CODEC: StreamCodec<ByteBuf, SeenConduitsPayload> = StreamCodec.composite(
            ChunkPos.STREAM_CODEC, SeenConduitsPayload::chunk,
            ByteBufCodecs.BOOL, SeenConduitsPayload::isOnAPanel,
            LitConduits.STREAM_CODEC.apply(ByteBufCodecs.list()), SeenConduitsPayload::lit,
            ::SeenConduitsPayload,
        )
    }
}
