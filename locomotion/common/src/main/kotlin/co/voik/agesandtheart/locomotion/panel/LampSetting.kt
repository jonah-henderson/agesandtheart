package co.voik.agesandtheart.locomotion.panel

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.util.StringRepresentable

/** When a lamp is lit, whatever its colour. */
enum class LampLitWhen(private val key: String) : StringRepresentable {
    NEVER("never"),
    ALWAYS("always"),
    TRAVELLING("travelling"),
    STOPPED("stopped"),
    ACCELERATING("accelerating"),
    DECELERATING("decelerating"),
    WAITING("waiting"),
    ;

    override fun getSerializedName(): String = key

    /** Whether a lamp set so is lit, its car as [readings] has it. */
    fun isLitBy(readings: PanelReadings): Boolean = when (this) {
        NEVER -> false
        ALWAYS -> true
        TRAVELLING -> readings.isMoving
        STOPPED -> !readings.isMoving
        ACCELERATING -> readings.isAccelerating
        DECELERATING -> readings.isDecelerating
        WAITING -> readings.isWaiting
    }

    companion object {
        val CODEC: Codec<LampLitWhen> = StringRepresentable.fromEnum(LampLitWhen::values)
    }
}

/** When a lamp is lit, and whether it blinks while it is. */
data class LampSetting(val litWhen: LampLitWhen = LampLitWhen.ALWAYS, val isBlinking: Boolean = false) {

    fun isLitBy(readings: PanelReadings): Boolean = litWhen.isLitBy(readings) && (!isBlinking || readings.isFlashLit)

    /**
     * The setting a click moves it on to: never lit, then each other way of being lit steady and then blinking, and round
     * again. A lamp never lit has no blinking one.
     */
    val next: LampSetting
        get() {
            val isLastOfItsWay = isBlinking || litWhen == LampLitWhen.NEVER
            if (!isLastOfItsWay) return copy(isBlinking = true)
            val ways = LampLitWhen.entries
            return LampSetting(ways[(litWhen.ordinal + 1) % ways.size], isBlinking = false)
        }

    /** Its name among the lang keys, as `lamp_<when>` with `_blinking` after where it blinks. */
    val key: String get() = "lamp_${litWhen.serializedName}" + if (isBlinking) "_blinking" else ""

    companion object {
        val STEADY = LampSetting()

        val CODEC: Codec<LampSetting> = RecordCodecBuilder.create { instance ->
            instance.group(
                LampLitWhen.CODEC.optionalFieldOf("lit_when", LampLitWhen.ALWAYS).forGetter(LampSetting::litWhen),
                Codec.BOOL.optionalFieldOf("blinking", false).forGetter(LampSetting::isBlinking),
            ).apply(instance, ::LampSetting)
        }
    }
}
