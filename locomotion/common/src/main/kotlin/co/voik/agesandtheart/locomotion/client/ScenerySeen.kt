package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.client.sendToServer
import co.voik.agesandtheart.locomotion.SceneryPayload
import co.voik.agesandtheart.locomotion.SettableAnchorBlock
import co.voik.agesandtheart.locomotion.WantSceneryPayload
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.core.BlockPos
import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3

/**
 * The scenery of each dock a player asked to see it of, marked purple: the blocks that are never its car's. The server keeps
 * it, and is asked again now and then. A client's own, kept until it leaves the world.
 */
object ScenerySeen {
    private data class Key(val dimension: ResourceKey<Level>, val dock: BlockPos)

    private class Shown {
        var askedAgainAt = 0L
        var faces: List<MarkedBlocks.Face> = emptyList()
    }

    private val shown = HashMap<Key, Shown>()

    fun isShown(level: Level, dock: BlockPos): Boolean = Key(level.dimension(), dock) in shown

    fun show(level: Level, dock: BlockPos, isShown: Boolean) {
        val key = Key(level.dimension(), dock)
        if (isShown) shown[key] = Shown() else shown -= key
    }

    fun received(payload: SceneryPayload) {
        val level = Minecraft.getInstance().level ?: return
        shown[Key(level.dimension(), payload.dock)]?.faces = MarkedBlocks.facesOf(payload.blocks)
    }

    fun forget() = shown.clear()

    fun submit(poseStack: PoseStack, collector: SubmitNodeCollector, camera: Vec3) {
        val level = Minecraft.getInstance().level ?: return
        fun isADockNoMore(key: Key) =
            key.dimension == level.dimension() && level.isLoaded(key.dock) && !SettableAnchorBlock.isADock(level.getBlockState(key.dock))
        shown.keys.removeIf(::isADockNoMore)
        for ((key, scenery) in shown) {
            if (key.dimension != level.dimension() || !key.dock.closerToCenterThan(camera, WantSceneryPayload.TOLD_WITHIN)) continue
            if (level.gameTime >= scenery.askedAgainAt) {
                sendToServer(WantSceneryPayload(key.dock))
                scenery.askedAgainAt = level.gameTime + ASKED_AGAIN_EVERY
            }
            MarkedBlocks.submit(scenery.faces, SCENERY, isSeenThroughTheGround = false, poseStack, collector, camera)
        }
    }

    /** How often the server is asked again, in ticks. */
    private const val ASKED_AGAIN_EVERY = 40L

    private val SCENERY = MarkedBlocks.Shades(upAndDown = 0x48B060FF, northAndSouth = 0x489848E8, eastAndWest = 0x488038C8)
}
