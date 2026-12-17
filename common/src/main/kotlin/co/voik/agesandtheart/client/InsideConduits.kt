package co.voik.agesandtheart.client

import co.voik.agesandtheart.optics.LightPulse
import co.voik.agesandtheart.optics.OpticalConduitBlock
import co.voik.ephemeris.Rgba
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.Minecraft
import net.minecraft.client.model.geom.builders.UVPair
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.client.resources.model.geometry.BakedQuad
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.resources.Identifier
import net.minecraft.util.ARGB
import net.minecraft.util.LightCoordsUtil
import net.minecraft.util.RandomSource
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3
import org.joml.Vector3f

/**
 * The walls of the conduits around whoever rides through them, seen from within: each conduit's own model with its faces
 * turned inward, lit in full, and the light it carries shining on its glass.
 *
 * Drawn only for the rider. A conduit's glass is seen through, so inward faces of its model's own would show through it
 * from outside and darken it for everyone.
 */
object InsideConduits {
    /** A conduit to draw the inside of, [from] the rider. */
    class Within(val from: Vec3, val state: BlockState)

    /** The conduit or station whoever looks out from light they ride is in just now, or null where they are in none. */
    fun lookedOutOf(partialTicks: Float): BlockPos? {
        val minecraft = Minecraft.getInstance()
        val pulse = minecraft.cameraEntity?.vehicle as? LightPulse ?: return null
        if (!minecraft.options.cameraType.isFirstPerson) return null
        return BlockPos.containing(pulse.getPosition(partialTicks))
            .takeIf { OpticalConduitBlock.isLaidThrough(pulse.level().getBlockState(it)) }
    }

    /** The conduits joined to the one [eye] is in, nearest first, or none where it is in none. */
    fun around(level: Level, eye: Vec3): List<Within> {
        val start = BlockPos.containing(eye)
        if (level.getBlockState(start).block !is OpticalConduitBlock) return emptyList()
        val found = linkedSetOf(start)
        val waiting = ArrayDeque(listOf(start))
        val around = mutableListOf<Within>()
        while (waiting.isNotEmpty() && around.size < MOST_DRAWN) {
            val conduit = waiting.removeFirst()
            val state = level.getBlockState(conduit)
            around += Within(Vec3.atLowerCornerOf(conduit).subtract(eye), state)
            for (side in Direction.entries) {
                val next = conduit.relative(side)
                val isJoined = state.getValue(OpticalConduitBlock.joinedProperty(side))
                val isAConduit = level.getBlockState(next).block is OpticalConduitBlock
                if (isJoined && isAConduit && found.add(next)) waiting += next
            }
        }
        return around
    }

    /** Draws the inside of each of [conduits], carrying light of [colour], from the pose of whoever is in them. */
    fun submit(poseStack: PoseStack, collector: SubmitNodeCollector, conduits: List<Within>, colour: Rgba) {
        if (conduits.isEmpty()) return
        val walls = conduits.flatMap { conduit -> facesOf(conduit.state).map { Wall(conduit, it) } }
        val blocksTexture = conduitsTexture(conduits.first().state)
        collector.submitCustomGeometry(poseStack, RenderTypes.entityTranslucentCull(blocksTexture)) { pose, buffer ->
            for (wall in walls) wall.draw(buffer) { at -> pose.pose().transformPosition(at.toVector3f()) }
        }
        val shone = Rgba(colour.red, colour.green, colour.blue, SHINES_ON_GLASS)
        collector.submitCustomGeometry(poseStack, AgeRenderTypes.lightThroughFog) { pose, buffer ->
            for (wall in walls.filterNot { it.isItsStripe }) {
                for (corner in TRIANGLES_INWARD) {
                    val at = wall.cornerOffTheWall(corner)
                    buffer.addVertex(pose.pose(), at.x.toFloat(), at.y.toFloat(), at.z.toFloat())
                        .setColor(shone.red, shone.green, shone.blue, shone.alpha)
                }
            }
        }
    }

    /** One face of a conduit's model, seen from within. */
    private class Wall(private val conduit: Within, private val quad: BakedQuad) {
        val isItsStripe: Boolean = quad.materialInfo().tintIndex() >= 0
        private val inward: Vec3 = quad.direction().opposite.unitVec3

        private fun corner(index: Int): Vec3 = quad.position(index).let { conduit.from.add(it.x().toDouble(), it.y().toDouble(), it.z().toDouble()) }

        fun cornerOffTheWall(index: Int): Vec3 = corner(index).add(inward.scale(OFF_THE_WALL))

        fun draw(buffer: VertexConsumer, placed: (Vec3) -> Vector3f) {
            val dye = conduit.state.getValue(OpticalConduitBlock.STRIPE).dye
            val tint = if (isItsStripe && dye != null) ARGB.opaque(dye.textureDiffuseColor) else UNTINTED
            for (index in INWARD) {
                val at = placed(corner(index))
                val uv = quad.packedUV(index)
                buffer.addVertex(
                    at.x, at.y, at.z, tint, UVPair.unpackU(uv), UVPair.unpackV(uv), OverlayTexture.NO_OVERLAY, LightCoordsUtil.FULL_BRIGHT,
                    // Upward whichever way it faces, so no wall is shaded darker than another.
                    0f, 1f, 0f,
                )
            }
        }
    }

    /** The texture every block's is laid out on, found from [conduit]'s own. */
    private fun conduitsTexture(conduit: BlockState): Identifier =
        Minecraft.getInstance().modelManager.blockStateModelSet.getParticleMaterial(conduit).sprite().atlasLocation()

    // NeoForge's own deprecation, steering to a form told the level and place, which common code cannot name.
    @Suppress("DEPRECATION")
    private fun facesOf(state: BlockState): List<BakedQuad> {
        val parts = mutableListOf<BlockStateModelPart>()
        Minecraft.getInstance().modelManager.blockStateModelSet.get(state).collectParts(RandomSource.create(ANY_SEED), parts)
        return parts.flatMap { part -> (Direction.entries + null).flatMap(part::getQuads) }
    }

    /** A face's corners the other way round, so it is seen from behind; and the same as two triangles. */
    private val INWARD = listOf(3, 2, 1, 0)
    private val TRIANGLES_INWARD = listOf(3, 2, 1, 3, 1, 0)

    /** What the light in a conduit, and the pulse they are, keep of their brightness to whoever rides there, who looks out past them. */
    const val LIGHT_KEPT_FROM_WITHIN = 0.15f

    private const val MOST_DRAWN = 64
    private const val UNTINTED = -1
    private const val ANY_SEED = 0L

    /** How brightly the light carried shines on the glass, and how far off it that is laid, in blocks. */
    private const val SHINES_ON_GLASS = 0.04f
    private const val OFF_THE_WALL = 0.004
}
