package co.voik.agesandtheart.client

import co.voik.agesandtheart.age.phenomena.Meteor
import kotlin.math.cos
import kotlin.math.sin

/**
 * How a meteor is drawn beyond its block: at its own size, wobbling and cracked by blows, and where it floats, bobbing
 * and swaying gently as an item does in water. The bob is drawn only, so the body's own place in the water is still.
 */
object MeteorPoses {

    fun pose(meteor: Meteor, state: MoltenLumpRenderState, partialTicks: Float) {
        state.sized = meteor.size
        state.wobble = Wobble.of(meteor.shaking, partialTicks)
        state.crackStage = Cracks.stageOf(meteor.brokenShare)
        if (!meteor.isAfloat) return
        // Out of step with its neighbours, by its id.
        val time = meteor.tickCount + partialTicks + meteor.id * OUT_OF_STEP
        state.bob = sin(time * BOB_RATE) * BOB_HEIGHT
        val swayAlong = meteor.id * OUT_OF_STEP
        state.sway = Wobble(sin(time * SWAY_RATE) * SWAY_DEGREES, cos(swayAlong), sin(swayAlong))
    }

    private const val OUT_OF_STEP = 17.0f

    /** A rise and fall of a tenth of a block over about three seconds, and a sway of a few degrees over five. */
    private const val BOB_RATE = 0.1f
    private const val BOB_HEIGHT = 0.05
    private const val SWAY_RATE = 0.06f
    private const val SWAY_DEGREES = 4.0f
}
