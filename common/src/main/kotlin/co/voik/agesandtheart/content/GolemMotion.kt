package co.voik.agesandtheart.content

import net.minecraft.util.Mth
import net.minecraft.world.entity.AnimationState

/** How an [AstriteGolem] moves, for the client drawing it: how far through a stride it is, and what else it is doing. */
class GolemMotion {

    /** A blow it strikes, and a shot it fires, each started as it happens. */
    val striking = AnimationState()
    val firing = AnimationState()

    private var pace = 0f
    private var paceBefore = 0f
    private var strides = 0f
    private var stridesBefore = 0f
    private var rested: Float? = null
    private var restedBefore = 0f
    private var wasFiring = false

    /** It moved [distance] blocks this tick. */
    fun walked(distance: Float) {
        paceBefore = pace
        stridesBefore = strides % 1f
        pace += (distance - pace) * CATCHES_UP
        strides = stridesBefore + pace / strideAt(pace)
    }

    fun tick(isResting: Boolean, isFiring: Boolean, tickCount: Int) {
        val towardRest = if (isResting) 1f else 0f
        restedBefore = rested ?: towardRest
        rested = Mth.approach(restedBefore, towardRest, 1f / SETTLES_IN)
        if (isFiring && !wasFiring) firing.start(tickCount)
        wasFiring = isFiring
    }

    /** Strides taken, of which only the part since the last whole one counts. */
    fun strides(partialTicks: Float): Float = Mth.lerp(partialTicks, stridesBefore, strides)

    /** How near it is to its full gait, from 0 standing to 1. */
    fun moving(partialTicks: Float): Float = (paceAt(partialTicks) / FULL_GAIT_FROM).coerceAtMost(1f)

    /** How much of its gait is a run rather than a walk, from 0 to 1. */
    fun running(partialTicks: Float): Float = runningAt(paceAt(partialTicks))

    /** How far it has settled to rest, from 0 to 1. */
    fun rested(partialTicks: Float): Float = Mth.lerp(partialTicks, restedBefore, rested ?: 0f)

    private fun paceAt(partialTicks: Float) = Mth.lerp(partialTicks, paceBefore, pace)

    private companion object {
        const val CATCHES_UP = 0.4f
        const val SETTLES_IN = 14f

        /** In blocks a tick: from what pace it takes full strides, and between which it goes from a walk to a run. */
        const val FULL_GAIT_FROM = 0.06f
        const val WALKS_TO = 0.12f
        const val RUNS_FROM = 0.3f

        /** The ground one stride of each gait covers, in blocks, as `walk` and `run` are animated, so no foot slides. */
        const val WALKING_STRIDE = 2.125f
        const val RUNNING_STRIDE = 3.625f

        fun runningAt(pace: Float): Float =
            Mth.smoothstep(Mth.clamp(Mth.inverseLerp(pace, WALKS_TO, RUNS_FROM), 0f, 1f))

        fun strideAt(pace: Float): Float = Mth.lerp(runningAt(pace), WALKING_STRIDE, RUNNING_STRIDE)
    }
}
