package co.voik.agesandtheart.locomotion.track

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.util.StringRepresentable
import java.util.Optional

/** A side of a car a door may be on, as the car faces. */
enum class DoorSide(private val key: String) : StringRepresentable {
    LEFT("left"),
    RIGHT("right"),
    TOP("top"),
    BOTTOM("bottom"),
    FRONT("front"),
    BACK("back"),
    ;

    override fun getSerializedName(): String = key

    companion object {
        val CODEC: Codec<DoorSide> = StringRepresentable.fromEnum(DoorSide::values)
    }
}

/** What a dock says of itself as a stop: what it is called, if anything, and which of a car's doors open there. */
data class StopSettings(val name: String? = null, val doors: Set<DoorSide> = ALL_DOORS) {

    val isPlain: Boolean get() = this == PLAIN

    companion object {
        val ALL_DOORS: Set<DoorSide> = DoorSide.entries.toSet()
        val PLAIN = StopSettings()

        /** The longest name a stop may have. */
        const val LONGEST_NAME = 48

        val DOORS_CODEC: Codec<Set<DoorSide>> =
            DoorSide.CODEC.listOf().xmap({ it.toSet() }, { doors -> doors.sortedBy(DoorSide::ordinal) })

        val CODEC: Codec<StopSettings> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.STRING.optionalFieldOf("name").forGetter { Optional.ofNullable(it.name) },
                DOORS_CODEC.optionalFieldOf("doors", ALL_DOORS).forGetter(StopSettings::doors),
            ).apply(instance) { name, doors -> StopSettings(name.orElse(null), doors) }
        }
    }
}
