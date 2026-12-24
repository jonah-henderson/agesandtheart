package co.voik.agesandtheart

import co.voik.agesandtheart.client.RendersBeyondItsBlock
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState
import net.minecraft.client.renderer.feature.ModelFeatureRenderer
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/** This renderer, culled by the box it says it draws within rather than by its block where it is one that says ([RendersBeyondItsBlock]). */
fun <T : BlockEntity, S : BlockEntityRenderState> BlockEntityRenderer<T, S>.culledByItsReach(): BlockEntityRenderer<T, S> =
    if (this is RendersBeyondItsBlock) ReachingRenderer(this, this) else this

private class ReachingRenderer<T : BlockEntity, S : BlockEntityRenderState>(
    private val inner: BlockEntityRenderer<T, S>,
    private val reach: RendersBeyondItsBlock,
) : BlockEntityRenderer<T, S> by inner {
    override fun extractRenderState(
        blockEntity: T,
        state: S,
        partialTicks: Float,
        cameraPosition: Vec3,
        breakProgress: ModelFeatureRenderer.CrumblingOverlay?,
    ) = inner.extractRenderState(blockEntity, state, partialTicks, cameraPosition, breakProgress)

    override fun shouldRenderOffScreen(): Boolean = inner.shouldRenderOffScreen()

    override fun getViewDistance(): Int = inner.viewDistance

    override fun shouldRender(blockEntity: T, cameraPosition: Vec3): Boolean = inner.shouldRender(blockEntity, cameraPosition)

    override fun getRenderBoundingBox(blockEntity: T): AABB = reach.renderBounds(blockEntity)
}
