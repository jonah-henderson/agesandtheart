package co.voik.agesandtheart.client

import co.voik.agesandtheart.client.panel.LinkingPanel
import co.voik.agesandtheart.optics.ConduitRuns
import co.voik.agesandtheart.optics.LitConduits
import co.voik.agesandtheart.optics.OpticalConduitBlock
import co.voik.agesandtheart.optics.SeenConduitsPayload
import co.voik.ephemeris.client.OffscreenLevelRender
import com.mojang.blaze3d.vertex.PoseStack
import java.util.WeakHashMap
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3

/**
 * The light in every conduit in sight, as the server last told of it chunk by chunk ([SeenConduitsPayload]), drawn
 * together ([BeamDrawing.submitCarried]). Whoever rides through a network sees its light dimmed, to look out past it.
 */
object LightInConduits {

    /** One network's lit conduits in a chunk, and their light as straight runs, worked out when first drawn. */
    private class Lit(val told: LitConduits) {
        var runs: List<ConduitRuns.Run>? = null
    }

    private val byLevel = WeakHashMap<Level, HashMap<Long, List<Lit>>>()

    /** The network last ridden through, kept through a station, which is no conduit of its. */
    private var ridden: Long? = null

    fun heard(payload: SeenConduitsPayload) {
        val level = (if (payload.isOnAPanel) LinkingPanel.showingLevel else Minecraft.getInstance().level) ?: return
        val chunks = byLevel.getOrPut(level) { HashMap() }
        val packed = ChunkPos.pack(payload.chunk.x, payload.chunk.z)
        if (payload.lit.isEmpty()) chunks.remove(packed) else chunks[packed] = payload.lit.map(::Lit)
    }

    fun emptied(level: Level, at: ChunkPos) {
        byLevel[level]?.remove(ChunkPos.pack(at.x, at.z))
    }

    /** A conduit changing, which may join it to something else with no change to what is lit. */
    fun noticed(level: Level, at: BlockPos, was: BlockState, now: BlockState) {
        if (was.block !is OpticalConduitBlock && now.block !is OpticalConduitBlock) return
        litAround(level, at).forEach { it.runs = null }
    }

    fun forget() {
        byLevel.clear()
        ridden = null
    }

    /** The colour of the light in the conduit at [at], or null where it is dark or is none. */
    fun colourAt(level: Level, at: BlockPos): Int? = litAround(level, at).firstOrNull { at in it.told.conduits }?.told?.colour

    private fun litAround(level: Level, at: BlockPos): List<Lit> = byLevel[level]?.get(ChunkPos.pack(at)).orEmpty()

    fun submit(poseStack: PoseStack, collector: SubmitNodeCollector, camera: Vec3) {
        val level = OffscreenLevelRender.levelBeingDrawn() ?: return
        val chunks = byLevel[level]?.takeIf { it.isNotEmpty() } ?: return
        val partialTicks = Minecraft.getInstance().deltaTracker.getGameTimeDeltaPartialTick(false)
        if (level === Minecraft.getInstance().level) ridden = riddenNow(level, partialTicks)
        val light = chunks.values.flatten().map { lit ->
            val runs = lit.runs ?: ConduitRuns.of(armsOf(level, lit.told)).also { lit.runs = it }
            val kept = if (lit.told.network == ridden) InsideConduits.LIGHT_KEPT_FROM_WITHIN else 1f
            BeamDrawing.Carried(runs, lit.told.colour, lit.told.strength, lit.told.network, kept)
        }
        BeamDrawing.submitCarried(poseStack, collector, light, camera, level.gameTime, partialTicks)
    }

    private fun riddenNow(level: Level, partialTicks: Float): Long? {
        val within = InsideConduits.lookedOutOf(partialTicks) ?: return null
        return litAround(level, within).firstOrNull { within in it.told.conduits }?.told?.network ?: ridden
    }

    private fun armsOf(level: Level, lit: LitConduits): Map<BlockPos, List<Direction>> = lit.conduits.associateWith { conduit ->
        val state = level.getBlockState(conduit)
        if (state.block !is OpticalConduitBlock) emptyList()
        else Direction.entries.filter { state.getValue(OpticalConduitBlock.joinedProperty(it)) }
    }
}
