package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.compat.ONLY_VERTEX_BINDING
import co.voik.agesandtheart.locomotion.Locomotion
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.renderpearl.api.pipeline.BindGroupLayout
import com.mojang.renderpearl.api.pipeline.BlendFunction
import com.mojang.renderpearl.api.pipeline.ColorTargetState
import com.mojang.renderpearl.api.pipeline.CompareOp
import com.mojang.renderpearl.api.pipeline.DepthStencilState
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology
import com.mojang.renderpearl.api.pipeline.RenderPipeline
import com.mojang.renderpearl.api.pipeline.UniformType
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.oit.OitPipelineSet
import net.minecraft.client.renderer.rendertype.RenderSetup
import net.minecraft.client.renderer.rendertype.RenderType
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3

/** Blocks of the world marked out in a see-through colour, over the outside of all of them together. */
object MarkedBlocks {
    /** One face of a marked block, by its block and which way it looks. */
    class Face(val block: BlockPos, val side: Direction)

    /** A colour, a shade apart by the way a face looks, so that the shape of what is marked shows. */
    class Shades(private val upAndDown: Int, private val northAndSouth: Int, private val eastAndWest: Int) {
        fun of(side: Direction): Int = when (side.axis) {
            Direction.Axis.Y -> upAndDown
            Direction.Axis.Z -> northAndSouth
            Direction.Axis.X -> eastAndWest
        }
    }

    /** The outside of [blocks]: every face with none of them against it. */
    fun facesOf(blocks: Set<BlockPos>): List<Face> =
        blocks.flatMap { block -> Direction.entries.filter { block.relative(it) !in blocks }.map { Face(block, it) } }

    /** Draws [faces] in [shades], over what is in front of them where [isSeenThroughTheGround]. */
    fun submit(faces: List<Face>, shades: Shades, isSeenThroughTheGround: Boolean, poseStack: PoseStack, collector: SubmitNodeCollector, camera: Vec3) {
        if (faces.isEmpty()) return
        collector.submitCustomGeometry(poseStack, if (isSeenThroughTheGround) THROUGH_THE_GROUND else IN_SIGHT) { pose, buffer ->
            for (face in faces) {
                val colour = shades.of(face.side)
                for (corner in CORNERS.getValue(face.side)) {
                    val x = (face.block.x + corner.x - camera.x).toFloat()
                    val y = (face.block.y + corner.y - camera.y).toFloat()
                    val z = (face.block.z + corner.z - camera.z).toFloat()
                    buffer.addVertex(pose, x, y, z).setColor(colour)
                }
            }
        }
    }

    /** How far past its block a mark stands, so it shows over the block's own faces. */
    private const val OUTSET = 0.01

    /** The corners of each side of a block, in order round it. */
    private val CORNERS: Map<Direction, List<Vec3>> = Direction.entries.associateWith { side ->
        val outward = side.unitVec3
        val across = if (side.axis == Direction.Axis.Y) Vec3(1.0, 0.0, 0.0) else Vec3(0.0, 1.0, 0.0)
        val along = outward.cross(across)
        val halfAcross = 0.5 + OUTSET
        val middle = Vec3(0.5, 0.5, 0.5).add(outward.scale(halfAcross))
        listOf(-1 to -1, 1 to -1, 1 to 1, -1 to 1).map { (first, second) ->
            middle.add(across.scale(first * halfAcross)).add(along.scale(second * halfAcross))
        }
    }

    /** Everything but how it blends and tests depth, which each stage of sorted transparency sets for itself. */
    private val SHARED: RenderPipeline.Snippet = RenderPipeline.builder()
        .withBindGroupLayout(
            BindGroupLayout.builder()
                .withUniform("DynamicTransforms", UniformType.UNIFORM_BUFFER)
                .withUniform("Projection", UniformType.UNIFORM_BUFFER)
                .build(),
        )
        .withVertexShader("core/position_color")
        .withFragmentShader("core/position_color")
        .withCull(false)
        .withVertexBinding(ONLY_VERTEX_BINDING, DefaultVertexFormat.POSITION_COLOR)
        .withPrimitiveTopology(PrimitiveTopology.QUADS)
        .buildSnippet()

    private val THROUGH_THE_GROUND: RenderType = renderType("track_obstructions", CompareOp.ALWAYS_PASS)
    private val IN_SIGHT: RenderType = renderType("marked_blocks", CompareOp.GREATER_THAN_OR_EQUAL)

    // NeoForge deprecates these for an extension of its own, which common cannot call.
    @Suppress("DEPRECATION")
    private fun renderType(name: String, shownWhere: CompareOp): RenderType {
        val depth = DepthStencilState(shownWhere, false)
        return RenderType.create(
            "${Locomotion.MOD_ID}_$name",
            RenderSetup.builder(
                RenderPipeline.builder(SHARED)
                    .withLocation(Locomotion.id("pipeline/$name"))
                    .withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
                    .withDepthStencilState(depth)
                    .build(),
            )
                .setOitPipelines(
                    OitPipelineSet.builder("${Locomotion.MOD_ID}_$name", RenderPipeline.builder(SHARED))
                        .withDepthBoundsModifier { it.withDepthStencilState(depth) }
                        .withTransmittanceModifier { it.withDepthStencilState(depth) }
                        .withAccumulateModifier { it.withDepthStencilState(depth) }
                        .build(),
                )
                .createRenderSetup(),
        )
    }
}
