package co.voik.agesandtheart.age.phenomena

import co.voik.agesandtheart.content.AgeContent
import co.voik.agesandtheart.location
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.registries.Registries
import net.minecraft.network.syncher.EntityDataAccessor
import net.minecraft.network.syncher.EntityDataSerializers
import net.minecraft.network.syncher.SynchedEntityData
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.damagesource.DamageType
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.ceil

/**
 * One burst of steam from a face of rock (design §5.2.2): a hiss and thickening wisps, then a jet straight out that
 * scalds and pushes.
 *
 * It stands at the mouth, in the middle of the face it comes from. Whatever is laid over the mouth ends it, as does
 * breaking the rock behind it. The client whose player is in the jet does the pushing for that player, since a client
 * moves its own.
 */
class SteamBurst(type: EntityType<out SteamBurst>, level: Level) : Entity(type, level) {

    private var heat = 0.0
    private var blowsForTicks = ORDINARY_TICKS

    private val out: Vec3 get() = Vec3.atLowerCornerOf(entityData.get(FACE).unitVec3i)
    private val reach: Double get() = entityData.get(REACH).toDouble()
    private val isBlowing: Boolean get() = entityData.get(BLOWING)

    override fun defineSynchedData(builder: SynchedEntityData.Builder) {
        builder.define(FACE, Direction.UP)
        builder.define(REACH, ORDINARY_REACH)
        builder.define(BLOWING, false)
    }

    override fun isPickable(): Boolean = false

    override fun canBeCollidedWith(against: Entity?): Boolean = false

    override fun hurtServer(level: ServerLevel, source: DamageSource, amount: Float): Boolean = false

    override fun tick() {
        val level = level()
        val length = clearLength()
        if (level is ServerLevel) {
            val isOver = tickCount > WARNS_FOR + blowsForTicks
            val hasNoVent = length < COVERED_WITHIN || level.getBlockState(ventAt()).isAir
            if (isOver || hasNoVent) return discard()
            if (tickCount == WARNS_FOR) entityData.set(BLOWING, true)
            beHeard(level)
        } else {
            beSeen(level, length)
        }
        if (isBlowing) blowOn(level, length)
    }

    private fun ventAt(): BlockPos = BlockPos.containing(position().subtract(out.scale(BEHIND_THE_MOUTH)))

    /** How far the jet gets, from the mouth to the first thing that stops it. */
    private fun clearLength(): Double {
        val mouth = position()
        val hit = level().clip(ClipContext(mouth, mouth.add(out.scale(reach)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this))
        return when {
            hit.type == HitResult.Type.MISS -> reach
            hit.isInside -> 0.0
            else -> hit.location.distanceTo(mouth)
        }
    }

    private fun jet(length: Double): AABB {
        val mouth = position()
        val axis = entityData.get(FACE).axis
        fun widened(along: Direction.Axis) = if (along == axis) 0.0 else HALF_WIDE
        return AABB(mouth, mouth.add(out.scale(length)))
            .inflate(widened(Direction.Axis.X), widened(Direction.Axis.Y), widened(Direction.Axis.Z))
    }

    private fun blowOn(level: Level, length: Double) {
        val caught = level.getEntities(this, jet(length)) { !it.isSpectator && it !is SteamBurst && isInTheOpen(it) }
        for (entity in caught) {
            if (entity.isLocalInstanceAuthoritative) shoveAlong(entity)
            if (level !is ServerLevel || entity !is LivingEntity || tickCount % SCALDS_EVERY != 0) continue
            entity.hurtServer(level, DamageSource(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(STEAM)), damage())
        }
    }

    /** Whether nothing solid stands between the mouth and [entity], which may be round a corner of the jet's sides. */
    private fun isInTheOpen(entity: Entity): Boolean =
        level().clip(ClipContext(position(), entity.boundingBox.center, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this))
            .type == HitResult.Type.MISS

    private fun shoveAlong(entity: Entity) {
        if (entity is Player && entity.abilities.flying) return
        val away = entity.boundingBox.center.subtract(position()).dot(out)
        val alreadyGoing = entity.deltaMovement.dot(out)
        val nearness = (1.0 - away / (reach + HALF_WIDE)).coerceIn(0.0, 1.0)
        val shove = (PUSH * nearness).coerceAtMost(FASTEST_PUSHED - alreadyGoing)
        if (shove > 0.0) entity.push(out.scale(shove))
    }

    private fun damage(): Float {
        val either = if (heat < 0.0) (ORDINARY_DAMAGE - LEAST_DAMAGE) / GENTLEST_HEAT else MOST_DAMAGE - ORDINARY_DAMAGE
        return (ORDINARY_DAMAGE + either * heat).toFloat()
    }

    /** Fire going out, borrowed: high and faint as it warns, low and loud as it blows. */
    private fun beHeard(level: ServerLevel) {
        if (tickCount % HEARD_EVERY != 1) return
        val risen = tickCount.toFloat() / WARNS_FOR
        val volume = if (isBlowing) ROAR else HISS * risen.coerceAtMost(1.0f)
        val pitch = if (isBlowing) ROAR_PITCH else HISS_PITCH
        level.playSound(null, x, y, z, SoundEvents.FIRE_EXTINGUISH, SoundSource.WEATHER, volume, pitch)
    }

    private fun beSeen(level: Level, length: Double) {
        if (!isBlowing) {
            val risen = (tickCount.toDouble() / WARNS_FOR).coerceAtMost(1.0)
            if (random.nextDouble() < risen) puff(level, from = 0.0, speed = WISP_SPEED, spread = WISP_SPREAD)
            return
        }
        repeat(ceil(length * PUFFS_A_BLOCK).toInt()) {
            val along = random.nextDouble() * length
            puff(level, along, JET_SPEED, spread = NARROWEST + (HALF_WIDE - NARROWEST) * along / reach)
        }
    }

    /** One puff [from] blocks along the jet, up to [spread] to either side of it. */
    private fun puff(level: Level, from: Double, speed: Double, spread: Double) {
        fun aside(outwards: Double) = if (abs(outwards) > 0.0) 0.0 else (random.nextDouble() * 2.0 - 1.0) * spread
        val at = position().add(out.scale(from)).add(aside(out.x), aside(out.y), aside(out.z))
        level.addParticle(ParticleTypes.CLOUD, at.x, at.y, at.z, out.x * speed, out.y * speed, out.z * speed)
    }

    /** Never saved: a burst is over in seconds. */
    override fun readAdditionalSaveData(input: ValueInput) = Unit

    override fun addAdditionalSaveData(output: ValueOutput) = Unit

    companion object {
        private val FACE: EntityDataAccessor<Direction> =
            SynchedEntityData.defineId(SteamBurst::class.java, EntityDataSerializers.DIRECTION)
        private val REACH: EntityDataAccessor<Float> =
            SynchedEntityData.defineId(SteamBurst::class.java, EntityDataSerializers.FLOAT)
        private val BLOWING: EntityDataAccessor<Boolean> =
            SynchedEntityData.defineId(SteamBurst::class.java, EntityDataSerializers.BOOLEAN)

        val STEAM: ResourceKey<DamageType> = ResourceKey.create(Registries.DAMAGE_TYPE, "steam".location())

        /** Opens one in the [face] of the rock at [vent]: [reach] blocks long, for [seconds], as hot as [heat]. */
        fun open(level: ServerLevel, vent: BlockPos, face: Direction, reach: Double, seconds: Double, heat: Double): SteamBurst? {
            val burst = AgeContent.STEAM_BURST.create(level, EntitySpawnReason.EVENT) ?: return null
            val mouth = Vec3.atCenterOf(vent).add(Vec3.atLowerCornerOf(face.unitVec3i).scale(CENTRE_TO_MOUTH))
            burst.setPos(mouth)
            burst.entityData.set(FACE, face)
            burst.entityData.set(REACH, reach.toFloat())
            burst.heat = heat
            burst.blowsForTicks = (seconds * TICKS_A_SECOND).toInt()
            level.addFreshEntity(burst)
            return burst
        }

        /** Whether a jet holds [entity] off the ground, where a server must not take it for flying. */
        @JvmStatic
        fun isHeldUp(entity: Entity): Boolean {
            val near = entity.boundingBox.inflate(SteamBursts.MOST_REACH)
            return entity.level().getEntitiesOfClass(SteamBurst::class.java, near)
                .any { it.isBlowing && it.jet(it.clearLength()).intersects(entity.boundingBox) }
        }

        /** Just off the face, so a carpet laid on it is over the mouth. */
        private const val CENTRE_TO_MOUTH = 0.51
        private const val BEHIND_THE_MOUTH = 0.1
        private const val COVERED_WITHIN = 0.05

        private const val TICKS_A_SECOND = 20
        private const val WARNS_FOR = 3 * TICKS_A_SECOND
        private const val ORDINARY_TICKS = 4 * TICKS_A_SECOND
        private const val ORDINARY_REACH = 4.0f

        private const val HALF_WIDE = 0.75
        private const val NARROWEST = 0.15

        /** Three times a fall's pull at the mouth, so that a floor's jet lifts whoever stands on it. */
        private const val PUSH = 0.25
        private const val FASTEST_PUSHED = 0.7

        /** As often as anything can be hurt again. */
        private const val SCALDS_EVERY = 10
        private const val GENTLEST_HEAT = 0.5
        private const val LEAST_DAMAGE = 1.0
        private const val ORDINARY_DAMAGE = 2.0
        private const val MOST_DAMAGE = 4.0

        private const val HEARD_EVERY = 6
        private const val HISS = 0.3f
        private const val HISS_PITCH = 1.8f
        private const val ROAR = 1.0f
        private const val ROAR_PITCH = 0.6f

        private const val PUFFS_A_BLOCK = 1.5
        private const val WISP_SPEED = 0.04
        private const val WISP_SPREAD = 0.3
        private const val JET_SPEED = 0.25
    }
}
