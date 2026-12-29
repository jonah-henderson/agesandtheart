package co.voik.agesandtheart.locomotion.track

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.util.StringRepresentable
import net.minecraft.world.level.levelgen.structure.BoundingBox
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

/**
 * Which side of a dock's track a car made there is built on: below for a car hung from its track, above for one standing on
 * it, and beside track running up for one held beside it.
 */
object BuildingSide {
    /** The side a car would be built on along track running along [along] while no bogey says: beside a shaft, toward its [platform]. */
    fun beforeAnyBogey(along: Direction.Axis, platform: Direction?): Direction = when {
        !along.isVertical -> Direction.DOWN
        platform != null && mayLie(platform, along) -> platform
        else -> Direction.NORTH
    }

    /** How far a dock's reach goes each way: where its scenery is remembered and its car's bogeys are looked for. */
    const val REACH = 32

    /** Whether a car may be built on [side] of track running along [along]: above or below level track, beside track running up. */
    fun mayLie(side: Direction, along: Direction.Axis): Boolean = if (along.isVertical) side.axis.isHorizontal else side.axis.isVertical

    /** The blocks about [dock] where its scenery is remembered and its car's bogeys are looked for. */
    fun reachAbout(dock: BlockPos): BoundingBox = BoundingBox(
        dock.x + from(REACH), dock.y + from(REACH), dock.z + from(REACH),
        dock.x + REACH / 2, dock.y + REACH / 2, dock.z + REACH / 2,
    )

    private fun from(size: Int) = -(size - 1) / 2
}

/**
 * What a dock says of itself as a stop: what it is called, if anything, and which of a car's doors open there.
 */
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
