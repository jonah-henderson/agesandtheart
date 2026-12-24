package co.voik.agesandtheart.locomotion.client

import net.minecraft.world.level.block.entity.BlockEntity
import co.voik.agesandtheart.client.RendersBeyondItsBlock
import co.voik.agesandtheart.locomotion.ball.CrystaliserBlock
import co.voik.agesandtheart.locomotion.ball.CrystaliserBlockEntity
import co.voik.agesandtheart.locomotion.ball.GravityBall
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState
import net.minecraft.client.renderer.feature.ModelFeatureRenderer
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.util.LightCoordsUtil
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

class CrystaliserRenderState : BlockEntityRenderState() {
    var middle: Vec3 = Vec3.ZERO
    var armAngle = 0.0
    var armLight = LightCoordsUtil.FULL_BRIGHT
}

/** The arm beneath a crystaliser, at rest or going round a ball it is forming. */
class CrystaliserRenderer(@Suppress("UNUSED_PARAMETER") context: BlockEntityRendererProvider.Context) :
    BlockEntityRenderer<CrystaliserBlockEntity, CrystaliserRenderState>, RendersBeyondItsBlock {

    override fun createRenderState() = CrystaliserRenderState()

    override fun extractRenderState(
        crystaliser: CrystaliserBlockEntity,
        state: CrystaliserRenderState,
        partialTicks: Float,
        cameraPosition: Vec3,
        breakProgress: ModelFeatureRenderer.CrumblingOverlay?,
    ) {
        super.extractRenderState(crystaliser, state, partialTicks, cameraPosition, breakProgress)
        val level = crystaliser.level ?: return
        val formedAt = CrystaliserBlock.formedBeneath(crystaliser.blockPos)
        state.middle = formedAt.subtract(Vec3.atLowerCornerOf(crystaliser.blockPos))
        state.armLight = LightCoordsUtil.getLightCoords(level, crystaliser.blockPos.below())
        val forming = level.getEntitiesOfClass(GravityBall::class.java, AABB(formedAt, formedAt).inflate(GravityBall.RADIUS))
            .firstNotNullOfOrNull { ball -> ball.formedAt(partialTicks)?.takeIf { ball.roll?.formedAt == formedAt } }
        state.armAngle = BallArms.angleAt(PARKED, forming ?: 0.0)
    }

    override fun submit(state: CrystaliserRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        BallArms.submit(state.middle, state.armAngle, state.armLight, poseStack, collector)
    }

    override fun shouldRenderOffScreen(): Boolean = true

    override fun getViewDistance(): Int = VIEW_DISTANCE

    override fun renderBounds(blockEntity: BlockEntity): AABB = AABB(blockEntity.blockPos).inflate(ARMS_REACH)

    private companion object {
        /** Where the arm rests and begins its turn: east, as a ball forms from there. */
        const val PARKED = 0.0
        const val VIEW_DISTANCE = 256

        /** Farther than its arms ever are from its block, in blocks. */
        const val ARMS_REACH = 4.0
    }
}
