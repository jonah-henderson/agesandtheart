package co.voik.agesandtheart.locomotion.client

import net.minecraft.client.renderer.block.BlockStateModelSet
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.model.geom.builders.UVPair
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.client.resources.model.geometry.BakedQuad
import net.minecraft.core.Direction
import net.minecraft.util.LightCoordsUtil
import net.minecraft.util.RandomSource
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3
import org.joml.Vector3f

/** A block drawn as a ghost of itself: its corner from where the pose stack stands, and whether it is drawn red. */
class GhostBlock(val corner: Vec3, val state: BlockState, val isWrong: Boolean)

/** Blocks drawn as they look, see-through or else solid, for showing where one should go or what was found. */
object GhostBlocks {
    private const val SEEN_THROUGH = 0x99FFFFFF.toInt()
    private const val SEEN_THROUGH_WRONG = 0x99FF5050.toInt()
    private const val SOLID = 0xFFFFFFFF.toInt()
    private const val SOLID_WRONG = 0xFFFF5050.toInt()
    private const val ANY_SEED = 0L
    private const val QUADS_KEPT = 256

    private val quadsOf = HashMap<BlockState, List<BakedQuad>>()

    /** The models [quadsOf] was read from, which a resource reload replaces. */
    private var readFrom: BlockStateModelSet? = null

    fun submit(ghosts: List<GhostBlock>, poseStack: PoseStack, collector: SubmitNodeCollector, isSeenThrough: Boolean = true) {
        val shown = if (isSeenThrough) SEEN_THROUGH else SOLID
        val shownWrong = if (isSeenThrough) SEEN_THROUGH_WRONG else SOLID_WRONG
        for ((texture, onIt) in ghosts.groupBy { textureOf(it.state) }) {
            collector.submitCustomGeometry(poseStack, RenderTypes.entityTranslucentCull(texture)) { pose, buffer ->
                for (ghost in onIt) {
                    val colour = if (ghost.isWrong) shownWrong else shown
                    for (quad in quads(ghost.state)) {
                        val normal = quad.direction().unitVec3
                        for (index in 0..<CORNERS) {
                            val at = quad.position(index)
                            val placed = pose.pose().transformPosition(
                                Vector3f((ghost.corner.x + at.x()).toFloat(), (ghost.corner.y + at.y()).toFloat(), (ghost.corner.z + at.z()).toFloat()),
                            )
                            val uv = quad.packedUV(index)
                            buffer.addVertex(
                                placed.x, placed.y, placed.z, colour, UVPair.unpackU(uv), UVPair.unpackV(uv), OverlayTexture.NO_OVERLAY,
                                LightCoordsUtil.FULL_BRIGHT, normal.x.toFloat(), normal.y.toFloat(), normal.z.toFloat(),
                            )
                        }
                    }
                }
            }
        }
    }

    private const val CORNERS = 4

    private fun textureOf(state: BlockState) =
        Minecraft.getInstance().modelManager.blockStateModelSet.getParticleMaterial(state).sprite().atlasLocation()

    // NeoForge's own deprecation, steering to a form told the level and place, which common code cannot name.
    @Suppress("DEPRECATION")
    private fun quads(state: BlockState): List<BakedQuad> {
        val models = Minecraft.getInstance().modelManager.blockStateModelSet
        if (models !== readFrom || quadsOf.size > QUADS_KEPT) quadsOf.clear()
        readFrom = models
        return quadsOf.getOrPut(state) {
            val parts = mutableListOf<BlockStateModelPart>()
            models.get(state).collectParts(RandomSource.create(ANY_SEED), parts)
            parts.flatMap { part -> (Direction.entries + null).flatMap(part::getQuads) }
        }
    }
}
