package co.voik.agesandtheart.locomotion.ride

import com.mojang.serialization.Codec
import net.minecraft.util.StringRepresentable

/**
 * The character of a ride: how a car sets off, pulls away and stops, in blocks a tick and ticks. It creeps off at
 * [creepSpeed], holds that for [creepTicks], pulls to [topSpeed] and runs at it until it is time to stop.
 *
 * That is its schedule on the level. Its motor answers a slope slowly, taking about [regainsSpeedIn] ticks to win back
 * speed a slope has given it or taken away, so it runs faster downhill and slower uphill. The longer that is, the more
 * gravity is felt; at zero it is not felt at all.
 */
enum class Pace(
    private val key: String,
    val creepSpeed: Double,
    val setOffTicks: Double,
    val creepTicks: Double,
    val topSpeed: Double,
    val pullTicks: Double,
    val stopTicks: Double,
    val regainsSpeedIn: Double,
) : StringRepresentable {
    ROUGH(
        "rough", creepSpeed = 0.12, setOffTicks = 20.0, creepTicks = 25.0, topSpeed = 1.1, pullTicks = 35.0, stopTicks = 24.0,
        regainsSpeedIn = 40.0,
    ),
    GENTLE(
        "gentle", creepSpeed = 0.12, setOffTicks = 30.0, creepTicks = 0.0, topSpeed = 0.5, pullTicks = 80.0, stopTicks = 80.0,
        regainsSpeedIn = 40.0,
    ),
    ;

    override fun getSerializedName(): String = key

    companion object {
        val CODEC: Codec<Pace> = StringRepresentable.fromEnum { Pace.entries.toTypedArray() }
    }
}
