package co.voik.agesandtheart.content

import co.voik.agesandtheart.location
import co.voik.agesandtheart.optics.ArmedBeams
import co.voik.agesandtheart.optics.Beam
import co.voik.agesandtheart.optics.LightRun
import co.voik.agesandtheart.optics.standingIn
import co.voik.agesandtheart.optics.Light
import co.voik.ephemeris.sky.LevelLooks
import co.voik.ephemeris.sky.SkyReading
import co.voik.ephemeris.sky.SkySpec
import java.util.EnumSet
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.core.particles.DustParticleOptions
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.registries.Registries
import net.minecraft.network.syncher.EntityDataAccessor
import net.minecraft.network.syncher.EntityDataSerializers
import net.minecraft.network.syncher.SynchedEntityData
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.ai.attributes.AttributeModifier
import net.minecraft.world.entity.ai.goal.Goal
import net.minecraft.world.level.LightLayer
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.entity.AgeableMob
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.TamableAnimal
import net.minecraft.world.entity.ai.attributes.AttributeSupplier
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.ai.goal.FloatGoal
import net.minecraft.world.entity.ai.goal.FollowOwnerGoal
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal
import net.minecraft.world.entity.ai.goal.RandomStrollGoal
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal
import net.minecraft.world.entity.ai.goal.target.OwnerHurtByTargetGoal
import net.minecraft.world.entity.ai.goal.target.OwnerHurtTargetGoal
import net.minecraft.world.entity.ai.targeting.TargetingConditions
import net.minecraft.world.entity.monster.Monster
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.SwingAnimation
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3

/**
 * A golem assembled out of astrite, which follows the one who assembled it (design §7.1.2).
 *
 * **A tamable rather than a golem, in the class hierarchy** — and that is the opposite of what it looks
 * like it should be. Nearly everything asked of this one lives on [TamableAnimal]: following, sitting when
 * told, teleporting when it cannot keep up, and fighting whatever attacks its owner. `AbstractGolem` is a
 * `PathfinderMob` on a different branch and carries what we do *not* want — village defence, offering
 * poppies, cracking — so extending the iron golem would have meant inheriting the wrong half and writing
 * the right half by hand.
 *
 * **It cannot outrun you and is not meant to.** Its speed is a sprint and no more, so anything faster —
 * skates, an elytra, a horse — leaves it behind, and the teleport that [FollowOwnerGoal] already carries is
 * what closes the gap. A companion that could match any speed would make the material's own skates
 * pointless.
 *
 * The breeding is inherited and unwanted: [getBreedOffspring] answers nothing and no breeding goal is
 * registered, which is the price of the branch that had everything else.
 *
 * **A beam ending on it charges it in the beam's colour** ([chargeColour]): an unfocused beam at sunlight's pace, and a
 * laser full in ten seconds. A beam of another colour than its charge's turns the charge over to it no sooner than it
 * would fill it from empty, the old charge firing meanwhile, and then the golem is full in the new colour; out of the
 * beam the turning waits, and a beam of a third colour starts it afresh. Sunlight and lamplight top it up without
 * changing its colour; spent, it is plain again, and the next beam on it charges it in its colour at once. Each shot
 * costs one charge however many it reaches, and every shot hurts as a plain one does, but for green's:
 * - red fires twice as fast and holds twice as much;
 * - orange reaches up to two more hostile creatures near what it aims at;
 * - yellow bounces on, three times in four, to the nearest hostile creature not yet hit, each bounce once the beam
 *   before it has faded, while the golem fires on as it would;
 * - green, while its owner is hurt and in sight, mends them half a heart a shot instead;
 * - cyan freezes what it hits ([Frozen]), and turns from a frozen creature to one that is not;
 * - blue fires only within five blocks, reaches every hostile creature in sight there, and holds on to each,
 *   shoving it away, until it is out of sight or of the simulated world, has stood still a second, or ten seconds
 *   have passed;
 * - magenta turns what it hits on its neighbours ([Muddled]), and turns from a muddled creature to one that is not.
 *
 * **It sees as its shots go** ([GolemLight.sees]): through clear glass and whatever else a beam passes, but not stained
 * glass, both to fire and to find something to fight.
 */
class AstriteGolem(type: EntityType<out AstriteGolem>, level: Level) : TamableAnimal(type, level) {

    /** Shots left in it, out of [capacity]. Synced so it can be drawn dimming as it empties. */
    var charge: Int
        get() = entityData.get(CHARGE)
        private set(value) = entityData.set(CHARGE, value.coerceIn(0, capacity))

    /** The colour of its charge: the last beam's on it, and white while plain. Synced so its shots are drawn in it. */
    var chargeColour: RimeColour
        get() = RimeColour.entries.getOrElse(entityData.get(CHARGE_COLOUR)) { RimeColour.WHITE }
        private set(value) = entityData.set(CHARGE_COLOUR, value.ordinal)

    /** The most charge it holds: twice as much red. */
    val capacity: Int get() = capacityOf(chargeColour)

    private fun capacityOf(colour: RimeColour): Int =
        if (colour == RimeColour.RED) FULL_CHARGE * RED_TIMES else FULL_CHARGE

    /** Each shot shown, from the creature it left to the one it reached, while it is. */
    val shownShots: List<Pair<Entity, Entity>>
        get() = entityData.get(SHOTS).split(SHOT_BETWEEN).mapNotNull { shot ->
            val (from, to) = shot.split(SHOT_TO).takeIf { it.size == 2 } ?: return@mapNotNull null
            val leaving = from.toIntOrNull()?.let(level()::getEntity) ?: return@mapNotNull null
            val reaching = to.toIntOrNull()?.let(level()::getEntity) ?: return@mapNotNull null
            leaving to reaching
        }

    /** How it moves as it is drawn, kept by the client. */
    val motion = GolemMotion()

    /** How far toward the next shot the light around it has brought it, never saved. */
    private var refilled = 0f
    private var refillRate = 0f
    private var laserReadyIn = 0

    /** The shots shown now, each with the bounces still to come after it. */
    private var shotsShown: List<Shown> = emptyList()

    /**
     * One shot shown, from [from] to [to], for [ticksLeft] more, and the yellow bounces to follow it once it fades; a
     * blue one that [punts] fades as soon as its punting ends.
     */
    private class Shown(
        val from: LivingEntity,
        val to: LivingEntity,
        var ticksLeft: Int,
        val then: List<Pair<LivingEntity, LivingEntity>> = emptyList(),
        val punts: Boolean = false,
    )

    /** How fast the beams on it charge it, and until when, never saved. */
    private var beamRate = 0f
    private var beamLitUntil = Long.MIN_VALUE

    /** The colour a beam is turning its charge over to, how far it has come in shots, and how fast, never saved. */
    private var turningTo: RimeColour? = null
    private var turned = 0f
    private var turnRate = 0f
    private var turnLitUntil = Long.MIN_VALUE

    /** What a blue shot is punting, by entity id. */
    private val punting = HashMap<Int, Punt>()

    /** One creature punted: for how many ticks more at most, where it last was, and for how long it has not moved. */
    private class Punt(var ticksLeft: Int, var lastAt: Vec3, var stillFor: Int = 0)

    private val firesEvery: Int get() = if (chargeColour == RimeColour.RED) FIRES_EVERY / RED_TIMES else FIRES_EVERY

    override fun defineSynchedData(builder: SynchedEntityData.Builder) {
        super.defineSynchedData(builder)
        builder.define(CHARGE, FULL_CHARGE)
        builder.define(CHARGE_COLOUR, RimeColour.WHITE.ordinal)
        builder.define(SHOTS, NO_SHOTS)
    }

    /** A beam of [colour] ends on it this tick: an unfocused one, or a laser where [focused]. */
    fun takeLight(colour: RimeColour, focused: Boolean) {
        if (colour != chargeColour && charge <= 0) chargeColour = colour
        val rate = if (focused) capacityOf(colour).toFloat() / LASER_FILLS_IN else 1f / TICKS_A_SHOT_IN_SUNLIGHT
        val now = level().gameTime
        if (colour == chargeColour) {
            beamRate = if (beamLitUntil >= now) maxOf(beamRate, rate) else rate
            beamLitUntil = now + Beam.HELD_FOR
            return
        }
        if (colour != turningTo) {
            turningTo = colour
            turned = 0f
        }
        turnRate = if (turnLitUntil >= now) maxOf(turnRate, rate) else rate
        turnLitUntil = now + Beam.HELD_FOR
    }

    /** Turns its charge a tick further toward the colour a beam on it is turning it to, and over once all is turned. */
    private fun turnOver(level: ServerLevel) {
        val colour = turningTo ?: return
        if (colour == chargeColour) {
            turningTo = null
            return
        }
        if (turnLitUntil < level.gameTime) return
        turned += turnRate
        if (tickCount % TURNING_SHOWN_EVERY == 0) {
            val across = bbWidth * MENDING_SPREAD
            val up = bbHeight * MENDING_SPREAD
            val motes = DustParticleOptions(colour.tint, 1.0f)
            val atTheBody = y + bbHeight * MENDED_UP_THE_BODY
            level.sendParticles(motes, x, atTheBody, z, TURNING_MOTES, across, up, across, MENDING_DRIFT)
        }
        if (turned < capacityOf(colour)) return
        chargeColour = colour
        charge = capacity
        turningTo = null
        turned = 0f
    }

    override fun registerGoals() {
        goalSelector.addGoal(SWIMMING, FloatGoal(this))
        goalSelector.addGoal(BEING_TOLD, PoweredOffGoal())
        goalSelector.addGoal(FIRING, FiringGoal())
        // **Swinging faster than vanilla's twenty ticks**, which is the one part of "harder-hitting" that
        // is not an attribute: `MeleeAttackGoal` hard-codes its interval, so it takes a subclass to say.
        goalSelector.addGoal(
            FIGHTING,
            object : MeleeAttackGoal(this, ATTACK_PACE, true) {
                override fun getAttackInterval(): Int = adjustedTickDelay(SWINGS_EVERY)
            },
        )
        goalSelector.addGoal(KEEPING_UP, FollowOwnerGoal(this, KEEPING_PACE, GETS_THIS_FAR, CLOSE_ENOUGH))
        goalSelector.addGoal(IDLING, RandomStrollGoal(this, WANDERING_PACE))
        goalSelector.addGoal(LOOKING, LookAtPlayerGoal(this, Player::class.java, NOTICES_AT))
        goalSelector.addGoal(LOOKING, RandomLookAroundGoal(this))

        // What it fights, in the order it decides: what hurt its owner, what its owner hit, what hurt it,
        // and then anything hostile on its own account.
        targetSelector.addGoal(FOR_ITS_OWNER, OwnerHurtByTargetGoal(this))
        targetSelector.addGoal(FOR_ITS_OWNER, OwnerHurtTargetGoal(this))
        targetSelector.addGoal(FOR_ITSELF, HurtByTargetGoal(this))
        // Seen as its shots see, through clear glass, rather than by vanilla's sight, which glass blocks: the goal's own
        // conditions check vanilla's sight whatever it is told, so they are told to leave it to the selector.
        val seenAsItsShotsSee = TargetingConditions.Selector { found, _ -> GolemLight.sees(this, found) }
        targetSelector.addGoal(
            ON_PATROL,
            object : NearestAttackableTargetGoal<Monster>(
                this, Monster::class.java, LOOKS_ABOUT_EVERY, false, false, seenAsItsShotsSee,
            ) {
                init {
                    targetConditions.ignoreLineOfSight()
                }
            },
        )
    }

    /**
     * Right-clicking it puts it to sleep and wakes it again, which is a dog's contract and reads the same. A shard in
     * hand never does: it mends a hurt golem, and does nothing to a whole one.
     *
     * Only for whoever assembled it — a golem that anybody could switch off is not a companion.
     */
    override fun mobInteract(player: Player, hand: InteractionHand): InteractionResult {
        val holding = player.getItemInHand(hand)
        if (holding.`is`(AgeContent.ASTRITE_SHARD)) {
            return if (health < maxHealth) mendWith(player, holding) else InteractionResult.CONSUME
        }
        if (!isOwnedBy(player)) return super.mobInteract(player, hand)
        if (level().isClientSide) return InteractionResult.SUCCESS
        val isAWeaponOrTool = holding.has(DataComponents.WEAPON) || holding.has(DataComponents.TOOL)
        val isAskingForItBack = player.isSecondaryUseActive && holding.isEmpty && !mainHandItem.isEmpty
        if (isAWeaponOrTool || isAskingForItBack) return swapHeldWith(player, hand)
        isOrderedToSit = !isOrderedToSit
        jumping = false
        navigation.stop()
        target = null
        return InteractionResult.SUCCESS
    }

    /**
     * A shard of what it is made of puts some of it back — an iron golem's contract, in this material.
     *
     * **Anybody may mend one, and only its owner may switch it off.** Repairing somebody's golem is a
     * kindness and there is no reason to forbid it; ordering one about is not.
     */
    private fun mendWith(player: Player, shard: net.minecraft.world.item.ItemStack): InteractionResult {
        val level = level()
        if (level !is ServerLevel) return InteractionResult.SUCCESS
        heal(MENDED_BY)
        shard.consume(ONE_SHARD, player)
        playSound(SoundEvents.IRON_GOLEM_REPAIR, REPAIR_VOLUME, REPAIR_PITCH)
        // **Seen as well as heard.** The sound alone left mending a thing you did rather than a thing that
        // happened (Jonah, 2026-09-09): a golem at full health and one just mended looked identical, and
        // the shard going out of the hand was the only sign it had worked. Astrite's own violet, so what
        // is going in is legible as the material rather than as a generic heal.
        level.sendParticles(
            MENDING,
            x,
            y + bbHeight * MENDED_UP_THE_BODY,
            z,
            MENDING_MOTES,
            bbWidth * MENDING_SPREAD,
            bbHeight * MENDING_SPREAD,
            bbWidth * MENDING_SPREAD,
            MENDING_DRIFT,
        )
        return InteractionResult.SUCCESS
    }

    /** What it holds and what [player] holds change hands: given a weapon or tool, or giving one back. */
    private fun swapHeldWith(player: Player, hand: InteractionHand): InteractionResult {
        val given = player.getItemInHand(hand)
        player.setItemInHand(hand, mainHandItem)
        setItemSlot(EquipmentSlot.MAINHAND, given)
        setGuaranteedDrop(EquipmentSlot.MAINHAND)
        playSound(SoundEvents.ITEM_FRAME_ADD_ITEM)
        return InteractionResult.SUCCESS
    }

    /** A blow with what it holds wears it as it would wear in a player's hand, which a mob's blow does not. */
    override fun doHurtTarget(level: ServerLevel, target: Entity): Boolean {
        val landed = super.doHurtTarget(level, target)
        if (landed && target is LivingEntity && !mainHandItem.isEmpty) mainHandItem.postHurtEnemy(target, this)
        return landed
    }

    override fun tick() {
        super.tick()
        if (level().isClientSide) motion.tick(isInSittingPose, shownShots.any { (from, _) -> from === this }, tickCount)
        val level = level() as? ServerLevel ?: return
        if (tickCount % LIGHT_READ_EVERY == 0) refillRate = refillRateIn(level)
        refillFromLight(if (beamLitUntil >= level.gameTime) maxOf(refillRate, beamRate) else refillRate)
        turnOver(level)
        if (laserReadyIn > 0) laserReadyIn--
        shoot(level)
        fadeShots(level)
        punt(level)
        slowWhenDrained()
    }

    override fun updateWalkAnimation(distance: Float) {
        super.updateWalkAnimation(distance)
        motion.walked(distance)
    }

    override fun swing(hand: InteractionHand, animation: SwingAnimation, sendToSwingingEntity: Boolean): Boolean {
        val hasBegun = super.swing(hand, animation, sendToSwingingEntity)
        if (hasBegun && level().isClientSide) motion.striking.start(tickCount)
        return hasBegun
    }

    private fun refillFromLight(rate: Float) {
        if (charge >= capacity) {
            refilled = 0f
            return
        }
        refilled += rate
        while (refilled >= 1f && charge < capacity) {
            refilled -= 1f
            charge++
        }
    }

    /**
     * Shots a tick the light where it stands gives back: sunlight quickly, by how much sun is up, then block light
     * slowly, and nothing in the dark.
     */
    private fun refillRateIn(level: ServerLevel): Float {
        val eyes = BlockPos.containing(eyePosition)
        val sunlight = if (level.getEffectiveSkyBrightness(eyes) >= SUNLIT) sunlightIn(level) else 0f
        if (sunlight > 0f) return sunlight / TICKS_A_SHOT_IN_SUNLIGHT
        return if (level.getBrightness(LightLayer.BLOCK, eyes) >= LAMPLIT) 1f / TICKS_A_SHOT_IN_LAMPLIGHT else 0f
    }

    /** How much sun is up against vanilla's one: each sun up, by its size and its brightness. */
    private fun sunlightIn(level: ServerLevel): Float {
        val sky = LevelLooks.anywhere(level)?.sky ?: SkySpec.VANILLA
        val sunsUp = SkyReading.of(sky, level.defaultClockTime).suns.filter { it.isUp }
        val sunlight = sunsUp.sumOf { sun ->
            val appearance = sun.body.appearance
            (appearance.angularSize / SkySpec.VANILLA_SUN_SIZE * appearance.tint.brightness).toDouble()
        }
        return sunlight.toFloat().coerceAtMost(MOST_SUNLIGHT)
    }

    private fun slowWhenDrained() {
        val speed = getAttribute(Attributes.MOVEMENT_SPEED) ?: return
        val isSlowed = speed.hasModifier(DRAINED_ID)
        when {
            charge <= 0 && !isSlowed -> speed.addTransientModifier(DRAINED)
            charge > 0 && isSlowed -> speed.removeModifier(DRAINED_ID)
        }
    }

    /** Whether it can shoot [aim]: charged, and [aim] alive, within its laser's [reach] and in sight, near or far. */
    private fun canFireAt(aim: LivingEntity?): Boolean {
        if (aim == null || !aim.isAlive || charge <= 0) return false
        return distanceTo(aim) <= reach && GolemLight.sees(this, aim)
    }

    /** How far it fires: a blue charge only close by, to fling what comes near. */
    private val reach: Double get() = if (chargeColour == RimeColour.BLUE) BLUE_REACH else LASER_REACH

    /**
     * A shot, when one is ready: mending its owner where it would, or else at what it fights, at arm's reach as well,
     * where it swings too. Asleep or without a mind it holds its fire.
     */
    private fun shoot(level: ServerLevel) {
        if (laserReadyIn > 0 || isOrderedToSit || isNoAi) return
        val owner = owner
        if (owner != null && canMendOwner()) return mend(level, owner)
        val aim = unaffectedInstead(level, target ?: return)
        if (canFireAt(aim)) fireAt(level, aim)
    }

    /**
     * What a cyan or magenta golem turns to from [aim] while its colour's effect is on [aim] (frozen or thawing, or
     * muddled): the nearest hostile creature in sight it is not on and that does not shrug it off, now its target. Any
     * other golem, or one with none such, keeps to [aim].
     */
    private fun unaffectedInstead(level: ServerLevel, aim: LivingEntity): LivingEntity {
        val effect = when (chargeColour) {
            RimeColour.CYAN -> Frozen.EFFECT
            RimeColour.MAGENTA -> Muddled.EFFECT
            else -> return aim
        }
        if (!aim.hasEffect(effect)) return aim
        val unaffected = hostilesInSight(level)
            .filter { !it.hasEffect(effect) && !GolemLight.shrugsOff(it) }
            .minByOrNull { distanceToSqr(it) } ?: return aim
        target = unaffected
        return unaffected
    }

    private fun fireAt(level: ServerLevel, aim: LivingEntity) {
        val colour = chargeColour
        val shots: List<Pair<LivingEntity, LivingEntity>> = when (colour) {
            RimeColour.ORANGE -> listOf(aim) + spreadFrom(level, aim)
            RimeColour.BLUE -> listOf(aim) + hostilesInSight(level).filter { it !== aim }
            else -> listOf(aim)
        }.map { this to it }
        for ((_, hit) in shots) strike(level, hit, colour)
        spend()
        val bounces = if (colour == RimeColour.YELLOW) bouncesFrom(level, aim) else emptyList()
        show(shots.map { (from, to) ->
            val punts = to.id in punting
            Shown(from, to, if (punts) PUNTED_FOR else LASER_SHOWN_FOR, bounces, punts)
        })
        playSound(SoundEvents.AMETHYST_BLOCK_RESONATE, LASER_VOLUME, LASER_PITCH)
    }

    /** Each shot shown a tick nearer fading, and a faded yellow one's next bounce struck and shown in its place. */
    private fun fadeShots(level: ServerLevel) {
        if (shotsShown.isEmpty()) return
        val still = mutableListOf<Shown>()
        for (shot in shotsShown) {
            if (shot.punts && shot.to.id !in punting) continue
            if (--shot.ticksLeft > 0) {
                still += shot
                continue
            }
            val (from, to) = shot.then.firstOrNull() ?: continue
            if (to.isAlive) strike(level, to, RimeColour.YELLOW)
            still += Shown(from, to, LASER_SHOWN_FOR, shot.then.drop(1))
        }
        shotsShown = still
        publishShots()
    }

    /** One shot reaching [hit], and what its [colour] does besides. */
    private fun strike(level: ServerLevel, hit: LivingEntity, colour: RimeColour) {
        val laser = level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(ArmedBeams.LASER)
        hit.hurtServer(level, DamageSource(laser, this), LASER_DAMAGE)
        when (colour) {
            RimeColour.CYAN -> {
                GolemLight.freeze(hit)
                val across = hit.bbWidth / 2.0
                val up = hit.bbHeight / 2.0
                level.sendParticles(ParticleTypes.SNOWFLAKE, hit.x, hit.y + up, hit.z, FLAKES, across, up, across, 0.0)
            }
            RimeColour.MAGENTA -> GolemLight.muddle(hit)
            RimeColour.BLUE -> if (!GolemLight.shrugsOff(hit)) punting[hit.id] = Punt(PUNTED_FOR, hit.position())
            else -> {}
        }
    }

    /** Up to [ORANGE_ALSO_REACHES] hostile creatures near [aim] besides it, nearest first, each in its own sight. */
    private fun spreadFrom(level: ServerLevel, aim: LivingEntity): List<LivingEntity> =
        level.getEntitiesOfClass(LivingEntity::class.java, aim.boundingBox.inflate(SPREADS_THIS_FAR)) {
            val isHostileOther = it !== aim && it !== this && GolemLight.isHostile(it)
            isHostileOther && distanceTo(it) <= LASER_REACH && GolemLight.sees(this, it)
        }.sortedBy { it.distanceToSqr(aim) }.take(ORANGE_ALSO_REACHES)

    /** A shot at [aim]'s bounces on, each from the last creature hit to the nearest hostile one not yet hit. */
    private fun bouncesFrom(level: ServerLevel, aim: LivingEntity): List<Pair<LivingEntity, LivingEntity>> {
        val shots = mutableListOf<Pair<LivingEntity, LivingEntity>>()
        val hit = mutableSetOf(aim)
        var from = aim
        while (shots.size < MOST_BOUNCES && random.nextFloat() < BOUNCES) {
            val bouncingFrom = from
            val next = level.getEntitiesOfClass(LivingEntity::class.java, from.boundingBox.inflate(BOUNCES_THIS_FAR)) {
                it !in hit && it !== this && GolemLight.isHostile(it) && GolemLight.sees(bouncingFrom, it)
            }.minByOrNull { it.distanceToSqr(bouncingFrom) } ?: break
            shots += from to next
            hit += next
            from = next
        }
        return shots
    }

    /** Every hostile creature within its laser's [reach] that it can see. */
    private fun hostilesInSight(level: ServerLevel): List<LivingEntity> {
        val reach = reach
        return level.getEntitiesOfClass(LivingEntity::class.java, boundingBox.inflate(reach)) {
            it !== this && GolemLight.isHostile(it) && distanceTo(it) <= reach && GolemLight.sees(this, it)
        }
    }

    /**
     * Pushes away, a tick more, everything a blue shot is punting: lifted at first, then shoved hard until it is out of
     * sight or of the simulated world, gone, has stood still for [STILL_LETS_GO] ticks, or [PUNTED_FOR] has passed.
     */
    private fun punt(level: ServerLevel) {
        val each = punting.entries.iterator()
        while (each.hasNext()) {
            val (id, punted) = each.next()
            val body = level.getEntity(id) as? LivingEntity
            val isOutOfReach = body == null || body.isRemoved || !level.isPositionEntityTicking(body.blockPosition())
            if (isOutOfReach || !body.isAlive || punted.ticksLeft <= 0 || !GolemLight.sees(this, body)) {
                each.remove()
                continue
            }
            val at = body.position()
            punted.stillFor = if (at.distanceToSqr(punted.lastAt) < STILL * STILL) punted.stillFor + 1 else 0
            punted.lastAt = at
            if (punted.stillFor >= STILL_LETS_GO) {
                each.remove()
                continue
            }
            val ticksLeft = punted.ticksLeft--
            val giving = PUNTS_A_TICK * (1.0 - body.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE))
            val away = Vec3(body.x - x, 0.0, body.z - z)
            if (giving <= 0.0 || away.lengthSqr() < 1.0e-6) continue
            val shoved = away.normalize().scale(giving)
            val moving = body.deltaMovement
            val rising = if (ticksLeft == PUNTED_FOR) PUNT_LIFT else moving.y
            body.setDeltaMovement(moving.x * HALF + shoved.x, rising, moving.z * HALF + shoved.z)
            body.needsSync = true
        }
    }

    /** Whether it would mend its owner now: green, charged, and its owner hurt and in sight. */
    private fun canMendOwner(): Boolean {
        if (chargeColour != RimeColour.GREEN || charge <= 0) return false
        val owner = owner ?: return false
        val isHurt = owner.isAlive && owner.health < owner.maxHealth
        return isHurt && owner.level() === level() && distanceTo(owner) <= LASER_REACH && GolemLight.sees(this, owner)
    }

    private fun mend(level: ServerLevel, owner: LivingEntity) {
        owner.heal(MENDS_BY)
        spend()
        show(listOf(Shown(this, owner, LASER_SHOWN_FOR)))
        level.sendParticles(ParticleTypes.HEART, owner.x, owner.y + owner.bbHeight, owner.z, 1, 0.2, 0.1, 0.2, 0.0)
        playSound(SoundEvents.AMETHYST_BLOCK_CHIME, LASER_VOLUME, LASER_PITCH)
    }

    /** One shot's charge spent; spent to nothing, it is plain again. */
    private fun spend() {
        charge--
        laserReadyIn = firesEvery
        if (charge <= 0) chargeColour = RimeColour.WHITE
    }

    /** [shots] shown besides those still showing. */
    private fun show(shots: List<Shown>) {
        shotsShown = shotsShown + shots
        publishShots()
    }

    private fun publishShots() {
        val shown = shotsShown.joinToString(SHOT_BETWEEN) { "${it.from.id}$SHOT_TO${it.to.id}" }
        if (shown != entityData.get(SHOTS)) entityData.set(SHOTS, shown)
    }

    /**
     * Doing nothing at all while it is switched off: vanilla's sitting still looks about, and gets up by itself to defend
     * its owner.
     */
    private inner class PoweredOffGoal : Goal() {
        init {
            flags = EnumSet.of(Flag.JUMP, Flag.MOVE, Flag.LOOK)
        }

        override fun canUse(): Boolean = isOrderedToSit && onGround() && !isInWater

        override fun canContinueToUse(): Boolean = isOrderedToSit

        override fun start() {
            navigation.stop()
            isInSittingPose = true
        }

        override fun stop() {
            isInSittingPose = false
        }
    }

    /** Standing to fire at what it fights from past arm's reach, or to mend its owner; [shoot] fires. */
    private inner class FiringGoal : Goal() {
        init {
            flags = EnumSet.of(Flag.MOVE, Flag.LOOK)
        }

        override fun canUse(): Boolean {
            val aim = target
            return canMendOwner() || (aim != null && canFireAt(aim) && distanceTo(aim) > MELEE_REACH)
        }

        override fun requiresUpdateEveryTick(): Boolean = true

        override fun start() {
            navigation.stop()
        }

        override fun tick() {
            val owner = owner
            val facing = if (owner != null && canMendOwner()) owner else target ?: return
            lookControl.setLookAt(facing, TURNS_TO_AIM, TURNS_TO_AIM)
        }
    }

    override fun addAdditionalSaveData(output: ValueOutput) {
        super.addAdditionalSaveData(output)
        output.putInt(CHARGE_KEY, charge)
        output.putString(CHARGE_COLOUR_KEY, chargeColour.key)
    }

    override fun readAdditionalSaveData(input: ValueInput) {
        super.readAdditionalSaveData(input)
        val colourKey = input.getStringOr(CHARGE_COLOUR_KEY, RimeColour.WHITE.key)
        chargeColour = RimeColour.entries.firstOrNull { it.key == colourKey } ?: RimeColour.WHITE
        charge = input.getIntOr(CHARGE_KEY, FULL_CHARGE)
    }

    /** Assembled, never bred, and it does not eat. */
    override fun getBreedOffspring(level: ServerLevel, partner: AgeableMob): AgeableMob? = null

    override fun isFood(stack: ItemStack): Boolean = false

    companion object {
        private val CHARGE: EntityDataAccessor<Int> =
            SynchedEntityData.defineId(AstriteGolem::class.java, EntityDataSerializers.INT)
        private val CHARGE_COLOUR: EntityDataAccessor<Int> =
            SynchedEntityData.defineId(AstriteGolem::class.java, EntityDataSerializers.INT)
        private val SHOTS: EntityDataAccessor<String> =
            SynchedEntityData.defineId(AstriteGolem::class.java, EntityDataSerializers.STRING)
        private const val NO_SHOTS = ""
        private const val SHOT_BETWEEN = ";"
        private const val SHOT_TO = ">"
        private const val CHARGE_KEY = "laser_charge"
        private const val CHARGE_COLOUR_KEY = "laser_colour"

        const val FULL_CHARGE = 48

        /** How many ticks a laser on it takes to fill it, whatever it holds. */
        private const val LASER_FILLS_IN = 200f

        /** How often a golem being turned to a new colour shows it, in ticks, and with how many motes. */
        private const val TURNING_SHOWN_EVERY = 10
        private const val TURNING_MOTES = 6

        /** Red: how many times as fast it fires and as much as it holds. */
        private const val RED_TIMES = 2

        /** Orange: how many more it reaches, and how far from what it aims at it looks for them. */
        private const val ORANGE_ALSO_REACHES = 2
        private const val SPREADS_THIS_FAR = 8.0

        /**
         * Yellow: the chance a shot bounces on from each it hits, how far from that one it looks for the next, and the
         * most bounces one shot makes.
         */
        private const val BOUNCES = 0.75f
        private const val BOUNCES_THIS_FAR = 16.0
        private const val MOST_BOUNCES = 16

        /** Green: what a shot mends, half a heart. */
        private const val MENDS_BY = 1.0f

        /** Blue: the longest a shot punts what it reaches, how hard a tick, and how high it lifts it at first. */
        private const val PUNTED_FOR = 200
        private const val PUNTS_A_TICK = 1.2
        private const val PUNT_LIFT = 0.6

        /** Blue: less than this far in a tick counts as standing still, and this many ticks of it lets go. */
        private const val STILL = 0.05
        private const val STILL_LETS_GO = 20
        private const val HALF = 0.5

        /** Cyan: the snowflakes about what it freezes. */
        private const val FLAKES = 12

        /** Charges every golem standing in one of [runs], in that run's colour, for one tick. */
        fun chargeAlong(level: ServerLevel, runs: List<LightRun>) {
            for (run in runs) {
                val colour = Light.nearestRimeColour(run.colour)
                for (golem in level.standingIn<AstriteGolem>(run)) golem.takeLight(colour, focused = !run.diffuse)
            }
        }

        /** Its laser: what a shot hurts, how often, and how far, in blocks; within [MELEE_REACH] it swings as well. */
        private const val LASER_DAMAGE = 6f
        private const val FIRES_EVERY = 20
        private const val LASER_REACH = 24.0

        /** Blue: how close it fires. */
        private const val BLUE_REACH = 5.0
        private const val MELEE_REACH = 3.0
        private const val LASER_SHOWN_FOR = 6
        private const val TURNS_TO_AIM = 30f
        private const val LASER_VOLUME = 1.0f
        private const val LASER_PITCH = 1.6f

        /** Sky light it counts as sunlit in, as a collector does, and block light it refills by at all. */
        private const val SUNLIT = 12
        private const val LAMPLIT = 8
        private const val TICKS_A_SHOT_IN_SUNLIGHT = 40f
        private const val TICKS_A_SHOT_IN_LAMPLIGHT = 400f
        private const val MOST_SUNLIGHT = 4f
        private const val LIGHT_READ_EVERY = 20

        private val DRAINED_ID: Identifier = "astrite_golem_drained".location()
        private val DRAINED = AttributeModifier(DRAINED_ID, -1.0 / 3.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL)

        /**
         * **Tougher than an iron golem but a lighter blow** (Jonah), its laser and whatever it is handed making up the
         * difference.
         *
         * The speed is the interesting one: it is a sprint, deliberately, so the thing keeps up with a
         * player on foot and with nothing else.
         */
        fun createAttributes(): AttributeSupplier.Builder = createMobAttributes()
            .add(Attributes.MAX_HEALTH, TOUGHER_THAN_IRON)
            .add(Attributes.ATTACK_DAMAGE, LIGHTER_THAN_IRON)
            .add(Attributes.MOVEMENT_SPEED, A_SPRINT)
            .add(Attributes.KNOCKBACK_RESISTANCE, IMMOVABLE)
            .add(Attributes.ATTACK_KNOCKBACK, SENDS_THEM_FLYING)
            .add(Attributes.STEP_HEIGHT, CLIMBS_A_BLOCK)

        /**
         * An iron golem is 100 and 15, and swings every twenty ticks; a held weapon adds its own damage to [LIGHTER_THAN_IRON].
         */
        private const val TOUGHER_THAN_IRON = 150.0
        private const val LIGHTER_THAN_IRON = 6.0
        private const val SWINGS_EVERY = 15

        /** What a shard puts back, against an iron ingot's 25 on the golem it is shaped after. */
        private const val MENDED_BY = 25.0f
        private const val ONE_SHARD = 1
        private const val REPAIR_VOLUME = 1.0f
        private const val REPAIR_PITCH = 1.0f

        /** What mending looks like: astrite's own violet, about the body. */
        private val MENDING = DustParticleOptions(AgeContent.ASTRITE_TINT, 1.0f)
        private const val MENDING_MOTES = 24
        private const val MENDING_SPREAD = 0.45
        private const val MENDED_UP_THE_BODY = 0.6
        private const val MENDING_DRIFT = 0.02

        /**
         * Fast enough to stay with somebody sprinting.
         *
         * **This is a ceiling, not a cruising speed, and that is why it is not 0.13.** `MoveControl` sets
         * a mob's speed to its attribute times the goal's modifier, in the same units a player's movement
         * speed uses — where walking is 0.1 and a sprint is 0.13. So a number equal to a sprint would make
         * this *slower* than one, because pathfinding never realises the ceiling: recalculating a route
         * after a moving target, cornering and stopping to re-aim all cost speed a player does not pay.
         * The ceiling is set well above a sprint so the realised pace can reach one, and the teleport
         * inside [FollowOwnerGoal] covers what is left (Jonah, walked: it was falling behind at 0.32).
         *
         * It still loses to skates and an elytra, which are far above even this.
         */
        private const val A_SPRINT = 0.42

        private const val IMMOVABLE = 1.0
        private const val SENDS_THEM_FLYING = 1.0
        private const val CLIMBS_A_BLOCK = 1.0

        /** How keenly it does each thing, against its own walking speed. */
        private const val ATTACK_PACE = 1.0
        private const val KEEPING_PACE = 1.0
        private const val WANDERING_PACE = 0.8

        /**
         * It sets off after you past this and stops this close, in blocks.
         *
         * Sooner than vanilla's ten: a companion that waits until you are ten blocks off spends the whole
         * time catching up, and never looks like it is *with* you.
         */
        private const val GETS_THIS_FAR = 6.0f
        private const val CLOSE_ENOUGH = 2.0f
        private const val NOTICES_AT = 8.0f

        /** Goal priorities, lowest first, which is how vanilla orders them. */
        private const val SWIMMING = 0
        private const val BEING_TOLD = 1
        private const val FIRING = 2
        private const val FIGHTING = 3
        private const val KEEPING_UP = 4
        private const val IDLING = 5
        private const val LOOKING = 6

        /** How often, about, it looks for something hostile to fight on its own account: vanilla's. */
        private const val LOOKS_ABOUT_EVERY = 10

        private const val FOR_ITS_OWNER = 1
        private const val FOR_ITSELF = 2
        private const val ON_PATROL = 3
    }
}
