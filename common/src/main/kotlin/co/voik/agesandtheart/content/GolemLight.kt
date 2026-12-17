package co.voik.agesandtheart.content

import co.voik.agesandtheart.location
import co.voik.agesandtheart.optics.Beam
import net.minecraft.core.BlockPos
import net.minecraft.core.Holder
import net.minecraft.core.particles.DustParticleOptions
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.tags.TagKey
import net.minecraft.world.effect.MobEffect
import net.minecraft.world.effect.MobEffectCategory
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.Mob
import net.minecraft.world.entity.ai.attributes.AttributeModifier
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.ai.memory.MemoryModuleType
import net.minecraft.world.entity.monster.Enemy
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.BeaconBeamBlock
import net.minecraft.world.level.block.state.BlockState
import kotlin.math.cos
import kotlin.math.sin

/**
 * What an astrite golem's coloured charge does to what it shoots (design §7.1.2): cyan freezes it, magenta turns it on
 * its neighbours, and blue punts it away. What [SHRUGS_OFF_GOLEM_LIGHT] names is only slowed by cyan and is neither
 * muddled nor punted.
 */
object GolemLight {
    /** What a golem's coloured shots only slow: the wither, the ender dragon, the warden and the elder guardian. */
    val SHRUGS_OFF_GOLEM_LIGHT: TagKey<EntityType<*>> =
        TagKey.create(Registries.ENTITY_TYPE, "shrugs_off_golem_light".location())

    fun shrugsOff(body: LivingEntity): Boolean = body.`is`(SHRUGS_OFF_GOLEM_LIGHT)

    /** Freezes [body] for [Frozen.FROZEN_FOR] ticks, then slows it while it thaws, unless it is frozen or thawing. */
    fun freeze(body: LivingEntity) {
        if (shrugsOff(body)) {
            body.addEffect(MobEffectInstance(MobEffects.SLOWNESS, Frozen.FROZEN_FOR, SLOWNESS_II))
            return
        }
        if (body.hasEffect(Frozen.EFFECT)) return
        val thawing = MobEffectInstance(Frozen.EFFECT, Frozen.FROZEN_FOR + Frozen.THAWING_FOR, Frozen.THAWING)
        body.addEffect(MobEffectInstance(Frozen.EFFECT, Frozen.FROZEN_FOR, Frozen.FROZEN, false, true, true, thawing))
    }

    /** Turns [body] on the creatures about it for [Muddled.LASTS_FOR] ticks. */
    fun muddle(body: LivingEntity) {
        if (body !is Mob || shrugsOff(body)) return
        body.addEffect(MobEffectInstance(Muddled.EFFECT, Muddled.LASTS_FOR))
    }

    /**
     * Whether [looking] sees [at] as a golem's shot would reach it: eye to eye, no further than [SIGHT_REACH], through
     * anything a beam passes ([Beam.passes]) but stained glass, which would colour a shot that cannot change colour.
     */
    fun sees(looking: LivingEntity, at: Entity): Boolean {
        val level = looking.level()
        if (at.level() !== level) return false
        val from = looking.eyePosition
        val to = at.eyePosition
        if (from.distanceToSqr(to) > SIGHT_REACH * SIGHT_REACH) return false
        val blocked = BlockGetter.traverseBlocks(from, to, level, { blocks, pos ->
            val state = blocks.getBlockState(pos)
            val stops = !letsShotsThrough(state, blocks, pos) && state.getCollisionShape(blocks, pos).clip(from, to, pos) != null
            if (stops) true else null
        }) { false }
        return blocked != true
    }

    private fun letsShotsThrough(state: BlockState, level: Level, pos: BlockPos): Boolean =
        state.block !is BeaconBeamBlock && Beam.passes(state, level, pos)

    /** As far as vanilla's own sight reaches. */
    private const val SIGHT_REACH = 128.0

    /** Whether [body] is a hostile creature a golem's spreading shots may reach. */
    fun isHostile(body: LivingEntity): Boolean = body is Enemy && body.isAlive && !body.isSpectator

    private const val SLOWNESS_II = 1
}

/**
 * Frozen by a cyan shot: held in place and after nothing, for five seconds, then slowed while it thaws for four more,
 * and frozen again by nothing until it has thawed. One effect at two strengths, the thawing one waiting under the
 * frozen.
 */
object Frozen {
    val EFFECT_ID: Identifier = "immobilized".location()

    const val FROZEN = 1
    const val THAWING = 0
    const val FROZEN_FOR = 100
    const val THAWING_FOR = 80

    /** As much as Slowness II while it thaws; frozen, it is held still whatever this says. */
    private const val THAWING_SLOWS_BY = -0.3

    val EFFECT_INSTANCE: MobEffect = FrozenEffect()
        .addAttributeModifier(
            Attributes.MOVEMENT_SPEED, EFFECT_ID, THAWING_SLOWS_BY, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL,
        )

    val EFFECT: Holder<MobEffect> by lazy { BuiltInRegistries.MOB_EFFECT.wrapAsHolder(EFFECT_INSTANCE) }

    private class FrozenEffect : MobEffect(MobEffectCategory.HARMFUL, COLOUR) {
        override fun shouldApplyEffectTickThisTick(duration: Int, amplifier: Int): Boolean = amplifier >= FROZEN

        override fun applyEffectTick(level: ServerLevel, body: LivingEntity, amplifier: Int): Boolean {
            if (body is Mob) {
                body.navigation.stop()
                body.target = null
                body.brain.eraseMemory(MemoryModuleType.ATTACK_TARGET)
            }
            body.setDeltaMovement(0.0, minOf(body.deltaMovement.y, 0.0), 0.0)
            body.setJumping(false)
            return true
        }
    }

    /** Ice, a little blue. */
    private const val COLOUR = 0x9FE6FF
}

/**
 * Muddled by a magenta shot: for five seconds it fights the nearest other hostile creature about it instead of
 * whatever it was after, and turns back to that creature whenever anything else draws it off. Motes of magenta circle
 * over its head while it is.
 */
object Muddled {
    val EFFECT_ID: Identifier = "confused".location()

    const val LASTS_FOR = 100

    val EFFECT_INSTANCE: MobEffect = MuddledEffect()

    val EFFECT: Holder<MobEffect> by lazy { BuiltInRegistries.MOB_EFFECT.wrapAsHolder(EFFECT_INSTANCE) }

    private const val LOOKS_THIS_FAR = 16.0

    /** The motes over its head: how many, how often, how wide a ring, how far above, and how fast they go round. */
    private const val MOTES = 3
    private const val SHOWN_EVERY = 3
    private const val RING = 0.45
    private const val OVER_THE_HEAD = 0.35
    private const val TURNS_A_TICK = 0.35
    private val MOTE = DustParticleOptions(COLOUR, 0.8f)

    private fun circleOverHead(level: ServerLevel, body: LivingEntity) {
        if (body.tickCount % SHOWN_EVERY != 0) return
        val y = body.y + body.bbHeight + OVER_THE_HEAD
        for (mote in 0..<MOTES) {
            val turn = body.tickCount * TURNS_A_TICK + mote * Math.PI * 2 / MOTES
            level.sendParticles(MOTE, body.x + cos(turn) * RING, y, body.z + sin(turn) * RING, 1, 0.0, 0.0, 0.0, 0.0)
        }
    }

    private class MuddledEffect : MobEffect(MobEffectCategory.HARMFUL, COLOUR) {
        override fun shouldApplyEffectTickThisTick(duration: Int, amplifier: Int): Boolean = true

        override fun applyEffectTick(level: ServerLevel, body: LivingEntity, amplifier: Int): Boolean {
            circleOverHead(level, body)
            if (body !is Mob) return true
            val after = body.target
            if (after != null && after.isAlive && after !== body && GolemLight.isHostile(after)) return true
            val nearest = level.getEntitiesOfClass(LivingEntity::class.java, body.boundingBox.inflate(LOOKS_THIS_FAR)) {
                it !== body && GolemLight.isHostile(it)
            }.minByOrNull { it.distanceToSqr(body) }
            body.target = nearest
            if (nearest == null) body.brain.eraseMemory(MemoryModuleType.ATTACK_TARGET)
            else body.brain.setMemory(MemoryModuleType.ATTACK_TARGET, nearest)
            return true
        }
    }

    /** Magenta, as the light that does it. */
    private const val COLOUR = 0xF52CE0
}
