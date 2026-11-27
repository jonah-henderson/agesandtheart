package co.voik.agesandtheart.content

import net.minecraft.network.syncher.EntityDataAccessor
import net.minecraft.network.syncher.EntityDataSerializers
import net.minecraft.network.syncher.SynchedEntityData
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.Entity
import kotlin.math.atan2

/** The synced keys an entity's [Shaking] is held in, defined once per entity class. */
class ShakingKeys(owner: Class<out Entity>) {
    val ticksLeft: EntityDataAccessor<Int> = SynchedEntityData.defineId(owner, EntityDataSerializers.INT)
    val strength: EntityDataAccessor<Float> = SynchedEntityData.defineId(owner, EntityDataSerializers.FLOAT)
    val bearing: EntityDataAccessor<Float> = SynchedEntityData.defineId(owner, EntityDataSerializers.FLOAT)
    val firstWay: EntityDataAccessor<Int> = SynchedEntityData.defineId(owner, EntityDataSerializers.INT)

    fun define(builder: SynchedEntityData.Builder) {
        builder.define(ticksLeft, 0)
        builder.define(strength, 0.0f)
        builder.define(bearing, 0.0f)
        builder.define(firstWay, 1)
    }
}

/**
 * A blow's wobble, as a boat's: ticks left of it, how hard it was (a boat's damage, which a boat sheds a point a tick),
 * the bearing it was struck along in radians, and which way it swings first, flipped each blow.
 */
class Shaking(private val entity: Entity, private val keys: ShakingKeys) {
    val ticksLeft: Int get() = entity.entityData.get(keys.ticksLeft)
    val strength: Float get() = entity.entityData.get(keys.strength)
    val bearing: Float get() = entity.entityData.get(keys.bearing)
    val firstWay: Int get() = entity.entityData.get(keys.firstWay)

    /** Set wobbling by a blow of [amount] from wherever [source] came from. */
    fun shakeFrom(source: DamageSource, amount: Float) {
        val from = source.sourcePosition ?: source.entity?.position()
        if (from != null) entity.entityData.set(keys.bearing, atan2(entity.z - from.z, entity.x - from.x).toFloat())
        entity.entityData.set(keys.firstWay, -firstWay)
        entity.entityData.set(keys.ticksLeft, SHAKES_FOR)
        entity.entityData.set(keys.strength, (strength + amount * SHAKEN_A_POINT).coerceAtMost(SHAKEN_AT_MOST))
    }

    /** One tick of settling, on both sides, so the swing counts down between the server's updates. */
    fun settle() {
        if (ticksLeft > 0) entity.entityData.set(keys.ticksLeft, ticksLeft - 1)
        if (strength > 0.0f) entity.entityData.set(keys.strength, (strength - 1.0f).coerceAtLeast(0.0f))
    }

    private companion object {
        const val SHAKES_FOR = 10
        const val SHAKEN_A_POINT = 10.0f
        const val SHAKEN_AT_MOST = 40.0f
    }
}
