package co.voik.agesandtheart.locomotion.ride

import com.mojang.serialization.Codec
import com.mojang.serialization.MapCodec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.BlockPos
import net.minecraft.util.StringRepresentable
import java.util.Optional

/** How a car's orientation is set: by the anchors it crosses, or locked or unlocked whatever they say. */
enum class OrientationMode(private val key: String) : StringRepresentable {
    AUTO("auto"),
    LOCKED("locked"),
    UNLOCKED("unlocked"),
    ;

    override fun getSerializedName(): String = key

    companion object {
        val CODEC: Codec<OrientationMode> = StringRepresentable.fromEnum(OrientationMode::values)
    }
}

/** Where a car's lock changes as it goes: past [at] blocks along its leg, it is [lock], or unlocked where that is null. */
data class LockChange(val at: Double, val lock: Lock?) {
    companion object {
        val CODEC: Codec<LockChange> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.DOUBLE.fieldOf("at").forGetter(LockChange::at),
                Lock.CODEC.optionalFieldOf("lock").forGetter { Optional.ofNullable(it.lock) },
            ).apply(instance) { at, lock -> LockChange(at, lock.orElse(null)) }
        }
    }
}

/**
 * What a car's lock along the way was worked out for: the leg through [route], from [from] blocks along it, onward or back
 * as [isOnward] says, or standing there where that is null.
 */
data class LockPlannedFor(val route: List<BlockPos>, val from: Double, val isOnward: Boolean?) {
    companion object {
        val CODEC: Codec<LockPlannedFor> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.listOf().fieldOf("route").forGetter(LockPlannedFor::route),
                Codec.DOUBLE.fieldOf("from").forGetter(LockPlannedFor::from),
                Codec.BOOL.optionalFieldOf("onward").forGetter { Optional.ofNullable(it.isOnward) },
            ).apply(instance) { route, from, isOnward -> LockPlannedFor(route, from, isOnward.orElse(null)) }
        }
    }
}

/**
 * A car's orientation lock along the way it goes: [base] where it sets off or stands, then each of [changes] as it passes
 * it, in the order it passes them, as worked out for [plannedFor]; where that is null they are yet to be worked out, and
 * [base] holds all the way.
 */
data class LockAlong(val base: Lock?, val changes: List<LockChange> = emptyList(), val plannedFor: LockPlannedFor? = null) {

    /** The lock where the car is held [along] blocks along its leg. */
    fun lockAt(along: Double): Lock? {
        val isOnward = plannedFor?.isOnward ?: return base
        fun isPast(change: LockChange) = if (isOnward) along > change.at + NEAR_ENOUGH else along < change.at - NEAR_ENOUGH
        val passed = changes.lastOrNull(::isPast)
        return if (passed != null) passed.lock else base
    }

    companion object {
        /** How near an anchor a car is held and still not past it. */
        const val NEAR_ENOUGH = 1e-3

        val NONE = LockAlong(null)

        /** Saved beside the line's other fields, its [base] under the name a lock always had. */
        val MAP_CODEC: MapCodec<LockAlong> = RecordCodecBuilder.mapCodec { instance ->
            instance.group(
                Lock.CODEC.optionalFieldOf("lock").forGetter { Optional.ofNullable(it.base) },
                LockChange.CODEC.listOf().optionalFieldOf("lock_changes", emptyList()).forGetter(LockAlong::changes),
                LockPlannedFor.CODEC.optionalFieldOf("lock_planned_for").forGetter { Optional.ofNullable(it.plannedFor) },
            ).apply(instance) { base, changes, plannedFor -> LockAlong(base.orElse(null), changes, plannedFor.orElse(null)) }
        }
    }
}
