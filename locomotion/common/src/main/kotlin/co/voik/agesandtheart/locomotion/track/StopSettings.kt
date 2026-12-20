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
 * The box a car made at a dock may fill: [width] across its track, [length] along it, and [height] out from it on [side],
 * below the dock for a car hung from its track, above for one standing on it, and beside track running up for one held
 * beside it. It is centred on the dock, a size that does not halve going a block further the way its axis runs.
 */
data class DockBox(val width: Int = 3, val height: Int = 4, val length: Int = 5, val side: Direction = Direction.DOWN) {

    /** This box, each side within its limits. */
    fun tidied(): DockBox = copy(width = width.coerceIn(1, WIDEST), height = height.coerceIn(1, TALLEST), length = length.coerceIn(1, LONGEST))

    /** The side it lies on about a dock whose track runs along [along]: its own where it may lie there, or else [fallback]'s. */
    fun sideAbout(along: Direction.Axis, fallback: Direction? = null): Direction = when {
        mayLie(side, along) -> side
        fallback != null && mayLie(fallback, along) -> fallback
        along.isVertical -> Direction.NORTH
        else -> Direction.DOWN
    }

    /** The blocks it covers about [dock], whose track runs along [along], on the side [sideAbout] says. */
    fun blocksAbout(dock: BlockPos, along: Direction.Axis, fallback: Direction? = null): BoundingBox {
        val out = sideAbout(along, fallback)
        fun from(size: Int) = -(size - 1) / 2
        fun to(size: Int) = size / 2
        fun rangeOn(axis: Direction.Axis): IntRange {
            val at = dock.get(axis)
            if (axis == out.axis) return if (out.axisDirection == Direction.AxisDirection.POSITIVE) at + 1..at + height else at - height..at - 1
            val size = if (axis == along) length else width
            return at + from(size)..at + to(size)
        }
        val xs = rangeOn(Direction.Axis.X)
        val ys = rangeOn(Direction.Axis.Y)
        val zs = rangeOn(Direction.Axis.Z)
        return BoundingBox(xs.first, ys.first, zs.first, xs.last, ys.last, zs.last)
    }

    companion object {
        const val WIDEST = 13
        const val TALLEST = 12
        const val LONGEST = 32

        /** Whether a box may lie on [side] of track running along [along]: above or below level track, beside track running up. */
        fun mayLie(side: Direction, along: Direction.Axis): Boolean = if (along.isVertical) side.axis.isHorizontal else side.axis.isVertical

        /** The largest box a dock may be set to, about [dock], whichever way its track runs and on whichever side. */
        fun everywhereAbout(dock: BlockPos): BoundingBox = BoundingBox(
            dock.x + from(LONGEST), dock.y + from(LONGEST), dock.z + from(LONGEST),
            dock.x + LONGEST / 2, dock.y + LONGEST / 2, dock.z + LONGEST / 2,
        )

        private fun from(size: Int) = -(size - 1) / 2

        /** As saved: its sizes and side; or, saved before boxes had sides, whether it stood above. */
        val CODEC: Codec<DockBox> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.INT.fieldOf("width").forGetter(DockBox::width),
                Codec.INT.fieldOf("height").forGetter(DockBox::height),
                Codec.INT.fieldOf("length").forGetter(DockBox::length),
                Direction.CODEC.optionalFieldOf("side").forGetter { Optional.of(it.side) },
                Codec.BOOL.optionalFieldOf("above", false).forGetter { false },
            ).apply(instance) { width, height, length, side, isAbove ->
                DockBox(width, height, length, side.orElse(if (isAbove) Direction.UP else Direction.DOWN))
            }
        }
    }
}

/**
 * What a dock says of itself as a stop: what it is called, if anything, which of a car's doors open there, and the box a car
 * made there may fill.
 */
data class StopSettings(val name: String? = null, val doors: Set<DoorSide> = ALL_DOORS, val box: DockBox = DockBox()) {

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
                DockBox.CODEC.optionalFieldOf("box", DockBox()).forGetter(StopSettings::box),
            ).apply(instance) { name, doors, box -> StopSettings(name.orElse(null), doors, box) }
        }
    }
}
