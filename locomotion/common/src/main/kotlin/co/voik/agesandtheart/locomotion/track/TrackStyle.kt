package co.voik.agesandtheart.locomotion.track

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.util.StringRepresentable
import net.minecraft.world.phys.Vec3

/** How many rails a track has. */
enum class Rails(private val key: String) : StringRepresentable {
    ONE("one"),
    TWO("two"),
    ;

    override fun getSerializedName(): String = key

    companion object {
        val CODEC: Codec<Rails> = StringRepresentable.fromEnum { Rails.entries.toTypedArray() }
    }
}

/** Which side of its track a car rides: hung beneath it, or standing on it. */
enum class Hold(private val key: String) : StringRepresentable {
    HANGING("hanging"),
    STANDING("standing"),
    ;

    override fun getSerializedName(): String = key

    companion object {
        val CODEC: Codec<Hold> = StringRepresentable.fromEnum { Hold.entries.toTypedArray() }
    }
}

/** What a track is built as, and so how a car rides it. */
data class TrackStyle(val rails: Rails, val hold: Hold) {

    /** Only a car hung from a single rail is free to swing out on a bend; two rails, or a rail beneath, hold it steady. */
    val swings: Boolean get() = rails == Rails.ONE && hold == Hold.HANGING

    /** Where a car's floor is from its track, in the car's own space. */
    val floor: Vec3 get() = when (hold) {
        Hold.HANGING -> Vec3(0.0, -HUNG_FLOOR_DROP, 0.0)
        Hold.STANDING -> Vec3(0.0, STANDING_FLOOR_RISE, 0.0)
    }

    /** What it is called in a command: `one_rail_hanging`, `two_rails_standing`. */
    val key: String get() = "${rails.serializedName}_${if (rails == Rails.ONE) "rail" else "rails"}_${hold.serializedName}"

    companion object {
        const val HUNG_FLOOR_DROP = 3.25
        const val STANDING_FLOOR_RISE = 0.7

        val ONE_RAIL_HANGING = TrackStyle(Rails.ONE, Hold.HANGING)
        val TWO_RAILS_HANGING = TrackStyle(Rails.TWO, Hold.HANGING)
        val TWO_RAILS_STANDING = TrackStyle(Rails.TWO, Hold.STANDING)

        val ALL: List<TrackStyle> = Rails.entries.flatMap { rails -> Hold.entries.map { hold -> TrackStyle(rails, hold) } }

        val CODEC: Codec<TrackStyle> = RecordCodecBuilder.create { instance ->
            instance.group(
                Rails.CODEC.fieldOf("rails").forGetter(TrackStyle::rails),
                Hold.CODEC.fieldOf("hold").forGetter(TrackStyle::hold),
            ).apply(instance, ::TrackStyle)
        }
    }
}
