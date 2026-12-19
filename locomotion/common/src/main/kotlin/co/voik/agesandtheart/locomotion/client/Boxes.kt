package co.voik.agesandtheart.locomotion.client

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/** Plain boxes in a block texture, which everything here is drawn of until it has models; tinted [colour], white leaving it be. */
object Boxes {
    const val WHITE = -1

    /** [box], a block of it to a block of the texture. */
    fun box(pose: PoseStack.Pose, buffer: VertexConsumer, light: Int, box: AABB, colour: Int = WHITE) {
        val corners = listOf(
            Vec3(box.minX, box.minY, box.minZ), Vec3(box.maxX, box.minY, box.minZ), Vec3(box.maxX, box.minY, box.maxZ), Vec3(box.minX, box.minY, box.maxZ),
            Vec3(box.minX, box.maxY, box.minZ), Vec3(box.maxX, box.maxY, box.minZ), Vec3(box.maxX, box.maxY, box.maxZ), Vec3(box.minX, box.maxY, box.maxZ),
        )
        solid(pose, buffer, light, light, corners, colour)
    }

    /** A length of beam [thick] square from [from] to [to], lit at each end. */
    fun beam(
        pose: PoseStack.Pose,
        buffer: VertexConsumer,
        from: Vec3,
        to: Vec3,
        right: Vec3,
        thick: Double,
        lightFrom: Int,
        lightTo: Int,
        colour: Int = WHITE,
    ) {
        val along = to.subtract(from).normalize()
        val side = right.scale(thick / 2)
        val rise = right.cross(along).scale(thick / 2)
        val corners = listOf(from, to).let { (near, far) ->
            listOf(
                near.subtract(side).subtract(rise), near.add(side).subtract(rise), far.add(side).subtract(rise), far.subtract(side).subtract(rise),
                near.subtract(side).add(rise), near.add(side).add(rise), far.add(side).add(rise), far.subtract(side).add(rise),
            )
        }
        solid(pose, buffer, lightFrom, lightTo, corners, colour)
    }

    /**
     * A solid of eight corners: the bottom's four, its near edge first from left to right and then its far edge back from
     * right to left, and the top's four in the same order.
     */
    fun solid(pose: PoseStack.Pose, buffer: VertexConsumer, lightNear: Int, lightFar: Int, corners: List<Vec3>, colour: Int = WHITE) {
        val middle = corners.fold(Vec3.ZERO, Vec3::add).scale(1.0 / corners.size)
        for (face in FACES) {
            val (first, second, third) = face.map(corners::get)
            val across = second.subtract(first)
            val down = third.subtract(second)
            val normal = across.cross(down).normalize()
            // Drawn from outside, whichever way round the corners turned out.
            val isInsideOut = normal.dot(first.subtract(middle)) < 0
            val order = if (isInsideOut) face.indices.reversed() else face.indices
            val outward = if (isInsideOut) normal.scale(-1.0) else normal
            val width = across.length().coerceAtMost(1.0).toFloat()
            val height = down.length().coerceAtMost(1.0).toFloat()
            for (turn in order) {
                val corner = corners[face[turn]]
                buffer.addVertex(pose, corner.x.toFloat(), corner.y.toFloat(), corner.z.toFloat())
                    .setColor(colour)
                    .setUv(if (turn == 1 || turn == 2) width else 0f, if (turn >= 2) height else 0f)
                    .setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(if (face[turn] % 4 < 2) lightNear else lightFar)
                    .setNormal(pose, outward.x.toFloat(), outward.y.toFloat(), outward.z.toFloat())
            }
        }
    }

    private val FACES = listOf(
        listOf(0, 1, 2, 3), listOf(4, 5, 6, 7), listOf(0, 1, 5, 4), listOf(3, 2, 6, 7), listOf(0, 3, 7, 4), listOf(1, 2, 6, 5),
    )
}
