package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.compat.ONLY_VERTEX_BINDING
import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.RailLine
import co.voik.agesandtheart.locomotion.TrackSweep
import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.CarBodyOf
import co.voik.agesandtheart.locomotion.body.Squared
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.CarRoom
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
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.oit.OitPipelineSet
import net.minecraft.client.renderer.rendertype.RenderSetup
import net.minecraft.client.renderer.rendertype.RenderType
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.SectionPos
import net.minecraft.resources.ResourceKey
import net.minecraft.util.Mth
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3

/**
 * The blocks in a car's way along all the track it can reach, marked red and seen through the ground, for each car a player
 * asked it of. The track is gone along a little each frame, over and over, so that what is built in the way later is marked
 * too; where it is not loaded, what was marked there is kept, and drawn once back within the render distance. A client's own, kept until it leaves the world.
 */
object TrackObstructions {
    private data class Key(val dimension: ResourceKey<Level>, val lineId: Int)

    /** One face of a marked block, by its block and which way it looks. */
    private class Face(val block: BlockPos, val side: Direction)

    private class Marks {
        var body: CarBody? = null
        var ahead: Iterator<CarPose>? = null
        var goesAgainAt = 0L
        var drawnAgainAt = 0L
        val foundThisTime = HashSet<BlockPos>()
        var foundLastTime: Set<BlockPos> = emptySet()
        var faces: List<Face> = emptyList()
    }

    private val marks = HashMap<Key, Marks>()

    fun isMarkedFor(level: Level, lineId: Int): Boolean = Key(level.dimension(), lineId) in marks

    fun mark(level: Level, lineId: Int) {
        marks[Key(level.dimension(), lineId)] = Marks()
    }

    fun unmark(level: Level, lineId: Int) {
        marks.remove(Key(level.dimension(), lineId))
    }

    fun forget() = marks.clear()

    fun submit(poseStack: PoseStack, collector: SubmitNodeCollector, camera: Vec3) {
        val level = Minecraft.getInstance().level ?: return
        marks.keys.removeIf { it.dimension == level.dimension() && LinesSeen.line(level, it.lineId) == null }
        for ((key, marked) in marks) {
            if (key.dimension != level.dimension()) continue
            val line = LinesSeen.line(level, key.lineId) ?: continue
            goOn(marked, line, level)
            if (level.gameTime >= marked.drawnAgainAt) {
                marked.faces = facesOf(stillInTheWay(marked, level, camera))
                marked.drawnAgainAt = level.gameTime + DRAWN_AGAIN_EVERY
            }
            submitFaces(marked.faces, poseStack, collector, camera)
        }
    }

    /** Goes on along the track of [line]'s car for as long as a frame allows, or, having been along it all, begins again once it is time. */
    private fun goOn(marked: Marks, line: RailLine, level: Level) {
        val body = CarBodyOf.line(level, line)
        if (body !== marked.body) {
            marked.body = body
            marked.ahead = null
            marked.goesAgainAt = level.gameTime
            marked.foundThisTime.clear()
            marked.foundLastTime = emptySet()
        }
        if (marked.ahead == null && level.gameTime < marked.goesAgainAt) return
        val ahead = marked.ahead ?: TrackSweep.poses(line, body, LinesSeen.networkIn(level), LinesSeen.clock.time).iterator().also { marked.ahead = it }
        val probe = CarRoom.BlockProbe(level, level::isLoaded)
        val stopsAt = System.nanoTime() + NANOS_A_FRAME
        while (System.nanoTime() < stopsAt) {
            if (!ahead.hasNext()) {
                val notLoaded = marked.foundLastTime.filterNot(level::isLoaded)
                marked.foundLastTime = marked.foundThisTime + notLoaded
                marked.foundThisTime.clear()
                marked.ahead = null
                marked.goesAgainAt = level.gameTime + GOES_AGAIN_AFTER
                return
            }
            marked.foundThisTime += CarRoom.blocksInTheWay(body, ahead.next(), probe)
        }
    }

    /** The blocks found within the render distance of [camera] that have not gone since, leaving out those that are cars standing as blocks. */
    private fun stillInTheWay(marked: Marks, level: Level, camera: Vec3): Set<BlockPos> {
        val furthest = SectionPos.sectionToBlockCoord(Minecraft.getInstance().options.effectiveRenderDistance).toDouble()
        fun isWithinTheRenderDistance(position: BlockPos) =
            Mth.lengthSquared(position.x + 0.5 - camera.x, position.z + 0.5 - camera.z) <= furthest * furthest
        val near = (marked.foundLastTime + marked.foundThisTime).filter(::isWithinTheRenderDistance)
        if (near.isEmpty()) return emptySet()
        val ofCars = LinesSeen.linesIn(level).flatMapTo(HashSet()) { blocksOfCar(it, level) }
        fun isStillThere(position: BlockPos) =
            !level.isLoaded(position) || !level.getBlockState(position).getCollisionShape(level, position).isEmpty
        return near.filterTo(HashSet()) { it !in ofCars && isStillThere(it) }
    }

    /** The blocks the car on [line] stands as, if it does. */
    private fun blocksOfCar(line: RailLine, level: Level): List<BlockPos> {
        val body = CarBodyOf.line(level, line)
        if (!StandingSeen.isStanding(level, line, body)) return emptyList()
        val squared = Squared.of(line.poseAt(LinesSeen.clock.time), body) ?: return emptyList()
        return body.blocks.keys.map(squared::worldOf)
    }

    /** The outside of [blocks]: every face with none of them against it. */
    private fun facesOf(blocks: Set<BlockPos>): List<Face> =
        blocks.flatMap { block -> Direction.entries.filter { block.relative(it) !in blocks }.map { Face(block, it) } }

    private fun submitFaces(faces: List<Face>, poseStack: PoseStack, collector: SubmitNodeCollector, camera: Vec3) {
        if (faces.isEmpty()) return
        collector.submitCustomGeometry(poseStack, THROUGH_THE_GROUND) { pose, buffer ->
            for (face in faces) {
                val colour = COLOURS.getValue(face.side.axis)
                for (corner in CORNERS.getValue(face.side)) {
                    val x = (face.block.x + corner.x - camera.x).toFloat()
                    val y = (face.block.y + corner.y - camera.y).toFloat()
                    val z = (face.block.z + corner.z - camera.z).toFloat()
                    buffer.addVertex(pose, x, y, z).setColor(colour)
                }
            }
        }
    }

    /** How long a frame spends going along a car's track, in nanoseconds. */
    private const val NANOS_A_FRAME = 1_000_000L

    /** How long after going along it all it goes along it again, in ticks. */
    private const val GOES_AGAIN_AFTER = 40L

    /** How often the marks are looked at for blocks that have gone, in ticks. */
    private const val DRAWN_AGAIN_EVERY = 4L

    /** How far past its block a mark stands, so it shows over the block's own faces. */
    private const val OUTSET = 0.01

    /** Red, see-through, and a shade apart by the way a face looks, so that the shape of what is marked shows. */
    private val COLOURS = mapOf(
        Direction.Axis.Y to 0x70FF5050,
        Direction.Axis.Z to 0x70E03838,
        Direction.Axis.X to 0x70C02828,
    )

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

    private val WHATEVER_IS_IN_FRONT = DepthStencilState(CompareOp.ALWAYS_PASS, false)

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

    // NeoForge deprecates these for an extension of its own, which common cannot call.
    @Suppress("DEPRECATION")
    private val THROUGH_THE_GROUND: RenderType = RenderType.create(
        "${Locomotion.MOD_ID}_track_obstructions",
        RenderSetup.builder(
            RenderPipeline.builder(SHARED)
                .withLocation(Locomotion.id("pipeline/track_obstructions"))
                .withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
                .withDepthStencilState(WHATEVER_IS_IN_FRONT)
                .build(),
        )
            .setOitPipelines(
                OitPipelineSet.builder("${Locomotion.MOD_ID}_track_obstructions", RenderPipeline.builder(SHARED))
                    .withDepthBoundsModifier { it.withDepthStencilState(WHATEVER_IS_IN_FRONT) }
                    .withTransmittanceModifier { it.withDepthStencilState(WHATEVER_IS_IN_FRONT) }
                    .withAccumulateModifier { it.withDepthStencilState(WHATEVER_IS_IN_FRONT) }
                    .build(),
            )
            .createRenderSetup(),
    )
}
