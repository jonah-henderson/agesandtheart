package co.voik.agesandtheart.age.phenomena

import net.minecraft.core.BlockPos
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Explosion
import net.minecraft.world.level.ExplosionDamageCalculator
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.material.FluidState
import java.util.Optional

/**
 * A blast whose rays reach only as far as one of [FARTHEST_TRACED]'s would, while it hurts and throws at its own strength.
 *
 * Vanilla walks every ray through the world even for a blast that breaks nothing, and only counts what they cross, for the
 * dust a client shows. A huge meteor's went on for a hundred blocks, which cost as much as cutting a crater. Everything a
 * ray crosses resists it more here, by as much as the blast is stronger.
 */
internal class ShortenedRays private constructor(blast: Float) : ExplosionDamageCalculator() {

    private val strongerBy = blast / FARTHEST_TRACED

    override fun getBlockExplosionResistance(
        explosion: Explosion,
        level: BlockGetter,
        pos: BlockPos,
        block: BlockState,
        fluid: FluidState,
    ): Optional<Float> {
        val resisted = super.getBlockExplosionResistance(explosion, level, pos, block, fluid)
            .map { (it + RESISTANCE_PADDING) * STEP }
            .orElse(0.0f)
        val spentHere = (resisted + SPENT_A_STEP) * strongerBy
        return Optional.of((spentHere - SPENT_A_STEP) / STEP - RESISTANCE_PADDING)
    }

    companion object {
        /** The calculator for a blast of this strength, or null, vanilla's own, for one whose rays are short enough. */
        fun of(blast: Float): ExplosionDamageCalculator? = if (blast > FARTHEST_TRACED) ShortenedRays(blast) else null

        private const val FARTHEST_TRACED = 11.0f

        /** What a ray loses each step whatever it crosses, how long a step is, and the padding on every resistance. */
        private const val SPENT_A_STEP = 0.225f
        private const val STEP = 0.3f
        private const val RESISTANCE_PADDING = 0.3f
    }
}
