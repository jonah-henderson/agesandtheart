package co.voik.agesandtheart.locomotion

import com.mojang.serialization.Codec
import com.mojang.serialization.MapCodec
import com.mojang.serialization.codecs.RecordCodecBuilder
import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.util.StringRepresentable

/** Which other cars a car gives way to by its category, before numbers are compared. */
enum class YieldsTo(private val key: String) : StringRepresentable {
    EVERY_CAR("every_car"),
    OCCUPIED_CARS("occupied_cars"),
    LOADED_CARS("loaded_cars"),
    HIGHER_PRIORITY("higher_priority"),
    NONE("none"),
    ;

    override fun getSerializedName(): String = key

    companion object {
        val CODEC: Codec<YieldsTo> = StringRepresentable.fromEnum(YieldsTo::values)
        val STREAM_CODEC: StreamCodec<ByteBuf, YieldsTo> = ByteBufCodecs.idMapper({ entries[it] }, YieldsTo::ordinal)
    }
}

/** A car's priority: what it [yieldsTo], and its [number], from [LOWEST] to [HIGHEST]. */
data class Priority(val yieldsTo: YieldsTo = YieldsTo.HIGHER_PRIORITY, val number: Int = USUAL_NUMBER) {
    companion object {
        const val LOWEST = 1
        const val HIGHEST = 1000
        const val USUAL_NUMBER = 500

        val USUAL = Priority()

        /** Saved as two fields beside a line's others. */
        val MAP_CODEC: MapCodec<Priority> = RecordCodecBuilder.mapCodec { instance ->
            instance.group(
                YieldsTo.CODEC.optionalFieldOf("yields_to", USUAL.yieldsTo).forGetter(Priority::yieldsTo),
                Codec.intRange(LOWEST, HIGHEST).optionalFieldOf("priority", USUAL_NUMBER).forGetter(Priority::number),
            ).apply(instance, ::Priority)
        }

        val STREAM_CODEC: StreamCodec<ByteBuf, Priority> = StreamCodec.composite(
            YieldsTo.STREAM_CODEC, Priority::yieldsTo,
            ByteBufCodecs.VAR_INT, Priority::number,
            ::Priority,
        )

        /** [number] held between [LOWEST] and [HIGHEST]. */
        fun numberWithin(number: Int): Int = number.coerceIn(LOWEST, HIGHEST)
    }
}

/** A car as priority weighs it: its [priority], and whether it carries a living rider or a container holding items. */
data class Ranked(val priority: Priority, val isOccupied: Boolean, val isLoaded: Boolean)

/** Which of two cars gives way to the other (`notes/rail-cars.md`, priority). */
object PriorityRule {
    /** Whether [car]'s category takes in [other]. */
    private fun takesIn(car: Ranked, other: Ranked): Boolean = when (car.priority.yieldsTo) {
        YieldsTo.EVERY_CAR -> true
        YieldsTo.OCCUPIED_CARS -> other.isOccupied
        YieldsTo.LOADED_CARS -> other.isLoaded
        YieldsTo.HIGHER_PRIORITY, YieldsTo.NONE -> false
    }

    /**
     * Whether [car] gives way to [other]: never where it yields to none, always where only the other does; else where its
     * category takes the other in and the other's does not take it in back, and where both or neither do, where the other's
     * number is higher. Two equal cars give way to neither, and the one sent first goes first.
     */
    fun yieldsTo(car: Ranked, other: Ranked): Boolean {
        val yieldsToNone = car.priority.yieldsTo == YieldsTo.NONE
        val otherYieldsToNone = other.priority.yieldsTo == YieldsTo.NONE
        if (yieldsToNone || otherYieldsToNone) return !yieldsToNone
        val takesTheOtherIn = takesIn(car, other)
        val isTakenInBack = takesIn(other, car)
        if (takesTheOtherIn != isTakenInBack) return takesTheOtherIn
        return other.priority.number > car.priority.number
    }

    /** Whether [car] waits at a holding dock or makes way for [other]: unless it outranks it, and never where it yields to none. */
    fun stepsAsideFor(car: Ranked, other: Ranked): Boolean = car.priority.yieldsTo != YieldsTo.NONE && !yieldsTo(other, car)

    /**
     * [cars] in the order they take free track: each the first, as listed, that gives way to none of those left, or where every
     * one gives way to another, the first left.
     */
    fun <T> inTurn(cars: List<T>, rankOf: (T) -> Ranked): List<T> {
        val ranks = cars.map(rankOf)
        val left = cars.indices.toMutableList()
        val ordered = ArrayList<T>(cars.size)
        while (left.isNotEmpty()) {
            fun givesWayToAnotherLeft(car: Int) = left.any { other -> other != car && yieldsTo(ranks[car], ranks[other]) }
            val next = left.firstOrNull { !givesWayToAnotherLeft(it) } ?: left.first()
            left.remove(next)
            ordered += cars[next]
        }
        return ordered
    }
}
