package co.voik.agesandtheart.client

import net.minecraft.util.Mth

/** A share from nought to one, moved a step a client tick toward one end or the other and read between ticks. */
internal class EasedOverTicks(private val risesOver: Int, private val fallsOver: Int) {
    private var before = 0.0f
    private var now = 0.0f

    val isNothing: Boolean get() = before == 0.0f && now == 0.0f

    fun tick(rising: Boolean) {
        before = now
        now = (if (rising) now + 1.0f / risesOver else now - 1.0f / fallsOver).coerceIn(0.0f, 1.0f)
    }

    /** Where it is [partialTick] of the way into this tick, eased at both ends. */
    fun at(partialTick: Float): Float = Mth.smoothstep(Mth.lerp(partialTick, before, now))

    fun forget() {
        before = 0.0f
        now = 0.0f
    }
}
