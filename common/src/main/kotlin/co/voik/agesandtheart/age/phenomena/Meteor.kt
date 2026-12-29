package co.voik.agesandtheart.age.phenomena

import co.voik.agesandtheart.content.AgeContent
import co.voik.agesandtheart.content.Shaking
import co.voik.agesandtheart.content.ShakingKeys
import co.voik.agesandtheart.location
import kotlin.math.sqrt
import kotlin.math.roundToInt
import net.minecraft.world.level.block.BaseFireBlock
import co.voik.agesandtheart.worldgen.feature.ImpactCrater
import kotlin.math.abs
import net.minecraft.core.BlockPos
import net.minecraft.core.particles.BlockParticleOption
import net.minecraft.core.particles.DustParticleOptions
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.registries.Registries
import net.minecraft.network.syncher.EntityDataAccessor
import net.minecraft.network.syncher.EntityDataSerializers
import net.minecraft.network.syncher.SynchedEntityData
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.tags.DamageTypeTags
import net.minecraft.tags.FluidTags
import net.minecraft.tags.ItemTags
import net.minecraft.tags.TagKey
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityDimensions
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.MoverType
import net.minecraft.world.entity.Pose
import net.minecraft.world.entity.item.FallingBlockEntity
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.entity.projectile.ThrowableProjectile
import net.minecraft.world.entity.vehicle.boat.AbstractBoat
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3

/**
 * One body coming in out of a meteor storm (design §5.2).
 *
 * **Not a volcanic bomb with a different texture**, though they share a renderer. A bomb arcs slowly on
 * purpose so you can read where it will land and move; a meteor comes in fast and nearly straight, and its
 * counterplay is not dodging the one you can see but being somewhere the storm is not. So they differ in
 * exactly the thing an entity is: how it flies.
 *
 * **What happens when it lands is the whole material design** (§7.1.2). Three blocks of cushion catch it
 * whole; slime hands all of its energy back; anything else and it shatters into a crater. The depth is the
 * same for every cushion on the reasoning that these arrive from space, and it is what makes the rule
 * teach itself — a body that comes down at sea is caught, and one that comes down on the shore digs a
 * crater the water fills deeper than three, so the next one there is caught too.
 */
class Meteor(type: EntityType<out Meteor>, level: Level) : ThrowableProjectile(type, level) {

    /**
     * Whether this one has been caught and come to rest.
     *
     * **One flag, four behaviours**, which is why it is a state and not four. Before it, a body flies
     * through fluid, glows, cannot be kept, and is landed by [overdue] if the world stopped ticking under
     * it. After it, the same body floats, cools, persists indefinitely and can be broken open. Watched,
     * because the cooling is drawn.
     */
    var settled: Boolean
        get() = entityData.get(SETTLED)
        set(value) = entityData.set(SETTLED, value)

    /** What is left of its re-entry glow as this client has seen it: whole in flight, and never more after it is caught. */
    private var reentryGlowLeft = 0.0f

    /**
     * How hot it looks, where [bySpeed] is how hot its speed says. In flight that is all; once caught it only ever
     * cools from there, so a shove or a fall off a cliff does not light it again, and one first seen caught is cold.
     */
    fun reentryGlow(bySpeed: Float): Float {
        reentryGlowLeft = if (settled) minOf(reentryGlowLeft, bySpeed) else FULL_GLOW
        return if (settled) reentryGlowLeft else bySpeed
    }

    /** The colour its storm burned in, or null for its own violet. Watched, because it is drawn. */
    var colour: String?
        get() = entityData.get(COLOURED).ifEmpty { null }
        set(value) = entityData.set(COLOURED, value ?: MeteorStorm.OWN_COLOUR)

    /** How many ticks a turn of its storm's colours takes, or null where they hold still. Watched, because it is drawn. */
    var cyclePeriod: Int?
        get() = entityData.get(COLOUR_CYCLE_PERIOD).takeIf { it > MeteorStorm.HOLDS_STILL }
        set(value) = entityData.set(COLOUR_CYCLE_PERIOD, value ?: MeteorStorm.HOLDS_STILL)

    override fun defineSynchedData(builder: SynchedEntityData.Builder) {
        builder.define(SETTLED, false)
        builder.define(COLOURED, MeteorStorm.OWN_COLOUR)
        builder.define(COLOUR_CYCLE_PERIOD, MeteorStorm.HOLDS_STILL)
        builder.define(TOUGHNESS, WHOLE)
        SHAKING.define(builder)
        builder.define(SIZE, MeteorStorm.A_STORMS_SIZE)
    }

    /** How big it is against a storm's body, which its box, its drawing and what it is worth scale by. Watched. */
    var size: Float
        get() = entityData.get(SIZE)
        set(value) = entityData.set(SIZE, value)

    override fun getDimensions(pose: Pose): EntityDimensions = super.getDimensions(pose).scale(size)

    override fun onSyncedDataUpdated(key: EntityDataAccessor<*>) {
        if (key == SIZE) refreshDimensions()
        super.onSyncedDataUpdated(key)
    }

    /** A blow's wobble, as a boat's. */
    val shaking = Shaking(this, SHAKING)

    /** How far it is to coming apart, nought to one, which its cracks are drawn from. */
    val brokenShare: Float get() = (1.0f - toughness / WHOLE).coerceIn(0.0f, 1.0f)

    /** Whether it lies caught in a fluid, by [liftHere]'s reading of where the fluid is. */
    val isAfloat: Boolean get() = settled && (surfaceAt(blockPosition()) != null || surfaceAt(blockPosition().below()) != null)

    /**
     * Hittable, in flight as well as at rest.
     *
     * A caught body has to be, or there would be no breaking it open. **In flight it is a stunt**: a
     * player who can hit a thing crossing twenty blocks a tick has earned what falls out of it, and has
     * bought off the crater into the bargain.
     */
    override fun isPickable(): Boolean = true

    /** But never by another body of the same storm, or a shower would knock itself down mid-air. */
    override fun canHitEntity(target: Entity): Boolean = target !is Meteor && super.canHitEntity(target)

    /** A caught one is shoved about like anything else lying around; one in flight is not. */
    override fun isPushable(): Boolean = settled

    /** It came in through an atmosphere. Fire is not what breaks one. */
    override fun fireImmune(): Boolean = true

    /**
     * Drawn from as far off as it is tracked.
     *
     * **Vanilla would draw one for the last forty-five blocks of a two-hundred-block flight**, because its
     * rule is the entity's own width times sixty-four and a meteor is a small thing carrying a very large
     * streak. So a body landing anywhere but at your feet arrived with no trail at all, which is exactly
     * what a walk reported (Jonah). Nothing about the rule is wrong in general; it is wrong for a thing
     * whose drawn size has nothing to do with its hitbox.
     */
    override fun shouldRenderAtSqrDistance(distance: Double): Boolean = distance < SEEN_FROM * SEEN_FROM

    /**
     * Barely any, and it hardly matters: a body arrives at a speed that makes its own path nearly straight,
     * so gravity here is a lean rather than a fall. It is [MeteorStorm] that decides how hard one comes in.
     */
    override fun getDefaultGravity(): Double = ALMOST_NONE

    override fun onHitEntity(hit: EntityHitResult) {
        super.onHitEntity(hit)
        val onTheServer = level() as? ServerLevel ?: return
        hit.entity.hurtServer(onTheServer, damageSources().thrown(this, getOwner()), STRUCK)
    }

    /**
     * What breaks one open, and what merely happens to it.
     *
     * **A pickaxe does what a pickaxe does — its own digging speed** (`ToolMaterial.speed`, two for wood
     * and nine for netherite), rather than a multiplier on whatever the swing was worth. Multiplying would
     * have a diamond *sword* nearly halving a meteor, which is silly; reading the digging speed gives the
     * ladder for nothing and needs no tier of our own to author. Anything else in hand is a few hits, bare
     * hands are a long job, and an arrow is worth exactly what an arrow is worth — which is what makes
     * shooting one down possible at all.
     */
    override fun hurtServer(level: ServerLevel, source: DamageSource, amount: Float): Boolean {
        if (shieldedFrom(source)) return false
        // A body larger than a storm's takes as many times the blows.
        toughness -= biteOf(source, amount) / size.coerceAtLeast(MeteorStorm.A_STORMS_SIZE)
        if (toughness > NOTHING_LEFT) {
            shaking.shakeFrom(source, amount)
            crumble(level, CRUMBS_A_BLOW)
            return true
        }
        breakOpen(level)
        return true
    }

    /** Crumbs of the rock it is drawn as, shed from where it is. */
    private fun crumble(level: ServerLevel, crumbs: Int) {
        val middle = boundingBox.center
        level.sendParticles(BlockParticleOption(ParticleTypes.BLOCK, ROCK.defaultBlockState()), middle.x, middle.y, middle.z, crumbs, CRUMBS_SPREAD, CRUMBS_SPREAD, CRUMBS_SPREAD, CRUMBS_SPEED)
    }

    /**
     * **Its own kind, and the things it arrived through.**
     *
     * A storm is hundreds of blasts among hundreds of bodies, so a body that could be broken by another
     * body's explosion is a shower that knocks itself out of the sky. Nothing else is excused — and
     * *deliberately* nothing else: a blast that is not a meteor's still tells, so anyone who works out how
     * to put TNT where a meteor is going to be has earned what falls out of it (Jonah).
     */
    private fun shieldedFrom(source: DamageSource): Boolean {
        val oneOfItsOwn = source.directEntity is Meteor
        val whatItCameThrough = source.`is`(DamageTypeTags.IS_FIRE) || source.`is`(DamageTypeTags.IS_DROWNING)
        return oneOfItsOwn || whatItCameThrough
    }

    private fun biteOf(source: DamageSource, amount: Float): Float {
        // Not a swing at all — an arrow, or a blast. Those are worth what they are worth.
        val swinging = source.directEntity as? LivingEntity ?: return amount
        val holding = swinging.mainHandItem
        if (holding.isEmpty) return BARE_HANDED
        if (!holding.`is`(ItemTags.PICKAXES)) return THE_WRONG_TOOL
        return holding.getDestroySpeed(Blocks.STONE.defaultBlockState())
    }

    /**
     * Broken open, wherever that happened.
     *
     * **The shards keep most of what it was doing** (Jonah), so one broken on the ground spills at your
     * feet and one shot out of the sky throws its astrite along the way it was going. Tracking them down
     * is the price of the shot.
     */
    private fun breakOpen(level: ServerLevel, shards: Int = worthBreaking(level)) {
        val flung = deltaMovement.scale(SHARDS_KEEP)
        repeat(shards) {
            val shard = ItemEntity(level, x, y, z, ItemStack(AgeContent.ASTRITE_SHARD))
            shard.deltaMovement = flung.add(scatterOf(level), scatterOf(level), scatterOf(level))
            level.addFreshEntity(shard)
        }
        crumble(level, CRUMBS_BROKEN)
        level.playSound(null, blockPosition(), SoundEvents.AMETHYST_BLOCK_BREAK, SoundSource.BLOCKS)
        discard()
    }

    private fun scatterOf(level: ServerLevel): Double = (level.random.nextDouble() - HALF) * SCATTERS_BY

    /**
     * What a body is worth: **nought to two for a storm's own size and as many times that as it is larger, and up to
     * three more the harder it lands.**
     *
     * Without the second half a weak storm is *strictly* the better farm (Jonah): every body paid the
     * same whatever it hit like, while a gentle one leaves a hole you patch and a fierce one leaves a base
     * you rebuild. Danger paying nothing inverts the whole premise of §7.
     *
     * **Each extra shard is its own roll against how fierce the body was**, which is the shape vanilla
     * uses for a bonus and is why it *ramps*. Sizing the ceiling instead made it step: with the ceiling
     * rounded, everything below half fury bought nothing at all and then it jumped, so half the range was
     * dead. This way every degree of fury is worth something.
     */
    private fun worthBreaking(level: ServerLevel): Int {
        val mostOfIt = (MOST_SHARDS * size).roundToInt()
        var shards = level.random.nextInt(mostOfIt + ONE_MORE)
        val fierce = MeteorStorm.fiercenessOf(blast)
        repeat(MOST_BESIDES) { if (level.random.nextDouble() < fierce) shards++ }
        return shards
    }

    /** What it has left before it comes apart. Saved, so a half-broken one stays half-broken, and watched, because its cracks are drawn. */
    private var toughness: Float
        get() = entityData.get(TOUGHNESS)
        set(value) = entityData.set(TOUGHNESS, value)

    override fun onHit(hit: HitResult) {
        super.onHit(hit)
        val level = level()
        if (level !is ServerLevel) return
        val at = if (hit is BlockHitResult) hit.blockPos else blockPosition()

        if (hit is BlockHitResult && level.getBlockState(at).`is`(REBOUNDS)) {
            reboundOff(level, hit)
            return
        }
        landOn(level, at)
    }

    /** Caught or shattered, whichever the ground it came to rest on deserves. */
    private fun landOn(level: ServerLevel, at: BlockPos) {
        if (cushionAround(level, at) >= CAUGHT_BY) {
            settle(level, at)
            return
        }
        shatter(level)
        discard()
    }

    /**
     * A body whose flight outlasted the world it was flying through comes down where it is, at once.
     *
     * **Because a chunk that stops ticking stops a meteor mid-air.** Run far enough from a storm and its
     * bodies are simply paused; walk back and they resume, arriving out of a clear sky seconds or minutes
     * after the storm that threw them (Jonah, walked). Neither leaving them hanging nor deleting them is
     * right — the crater is the reward, and coming back to a landscape nothing happened to is the loop
     * broken. So it lands: by the time you return, the thing has been and gone, which is the truth.
     *
     * Measured against the **world's** clock rather than its own, since its own is what stopped.
     */
    private fun overdue(level: ServerLevel): Boolean = level.gameTime - thrownAt > A_WHOLE_FLIGHT

    private fun comeDownNow(level: ServerLevel) {
        // **On its way up, it is not late — it is bouncing** (Jonah, walked). A body climbing off a slime
        // block has done nothing wrong and there is no sense in snapping it to the ground and setting it
        // off; it simply goes, the way it would have if the chunk had held on a moment longer.
        if (deltaMovement.y > STILL_CLIMBING) {
            discard()
            return
        }
        // **Where it is, before where the column ends.** Deep water slows a body to a stop long before it
        // reaches the bed, so one that ran out of time is often already lying in three blocks of the very
        // thing that would have caught it.
        if (cushionAround(level, blockPosition()) >= CAUGHT_BY) {
            settle(level, blockPosition())
            return
        }
        val surface = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, blockPosition())
        setPos(surface.x + MIDDLE, surface.y.toDouble(), surface.z + MIDDLE)
        // The heightmap answers with the free space *above* the column, and the cushion has to be read
        // from the block itself — testing the air is how one that came down on water or on a wool pad
        // went off anyway (Jonah, walked).
        landOn(level, surface.below())
    }

    /**
     * Sent back the way it came with everything it arrived with.
     *
     * **A hundred per cent of the energy, which is not physical and is the point** (Jonah): slime is the
     * one block in the game built to give energy back, and something arriving at this speed should do
     * something absurd when it meets one. Not discarded, so it goes on being a meteor until it finds
     * somewhere that is not slime.
     */
    private fun reboundOff(level: ServerLevel, hit: BlockHitResult) {
        val face = hit.direction
        val arriving = deltaMovement
        // Reflected about the face it struck, which for an axis-aligned face is one component negated.
        deltaMovement = arriving.with(face.axis, -arriving.get(face.axis))
        level.playSound(null, hit.blockPos, SoundEvents.SLIME_BLOCK_HIT, SoundSource.BLOCKS)
    }

    /**
     * Caught whole — and it stays, which is the point of catching one.
     *
     * **It does not become a block and it does not spill items** (Jonah). Either would end the thing as an
     * object, and the object is the reward: what a pond you dug and stocked with three blocks of water
     * gets you is a meteor lying in it, visibly the one you watched come down. Turning it into astrite is
     * a second act, and one you have to go and do.
     */
    private fun settle(level: ServerLevel, at: BlockPos) {
        if (level.getFluidState(at).`is`(FluidTags.WATER)) MeteorSplash.make(level, x, surfaceAbove(level, at), z)
        // **Past the most a level keeps caught, it comes apart instead, and pays nothing**: a long storm over the sea
        // would otherwise leave hundreds afloat.
        if (caughtIn(level) >= MOST_CAUGHT) {
            breakOpen(level, shards = NO_SHARDS)
            return
        }
        settled = true
        // **Its momentum is not taken off it**, which is what buys the rolling and the cooling both: it
        // ploughs into what caught it and is slowed by drag rather than by decree, and the glow is drawn
        // off how fast it is going, so it dims as it comes to rest instead of switching off.
        //
        // **Unless honey caught it** (`#agesandtheart:grips_a_meteor`), which stops one dead where it
        // landed — the property honey already has over everything else in the game, so it needs no
        // teaching. The cost is that such a body goes cold at once rather than fading, the glow being
        // read off speed; a thing gripped by honey having stopped instantly is the point of it.
        if (level.getBlockState(at).`is`(GRIPS)) deltaMovement = Vec3.ZERO
        level.playSound(null, at, SoundEvents.LAVA_EXTINGUISH, SoundSource.BLOCKS)
    }

    /** How many are lying caught in [level] now. */
    private fun caughtIn(level: ServerLevel): Int = level.getEntities(AgeContent.METEOR, Meteor::settled).size

    /** The top of the water [at] is in. */
    private fun surfaceAbove(level: ServerLevel, at: BlockPos): Double {
        var top = at
        while (level.getFluidState(top.above()).`is`(FluidTags.WATER)) top = top.above()
        return surfaceAt(top) ?: (top.y + 1.0)
    }

    /**
     * How it lies once it has been caught: floating where it was caught, or rolling where it was not.
     *
     * **Water and lava hold one up rather than swallowing it** (Jonah), which is also the picture the
     * catching rule was always painting — a cushion deep enough to take the fall is deep enough to float
     * what it caught. It bobs because the push does not stop the instant it breaks the surface.
     */
    private fun bobAbout() {
        deltaMovement = deltaMovement.add(NO_DRIFT, liftHere(), NO_DRIFT).scale(SLOWS_BY)
        // Once the bobbing has damped down to nothing worth drawing, stop it outright — otherwise a
        // rounding error keeps a rock trembling in a pond for ever (Jonah, walked).
        if (abs(deltaMovement.y) < COME_TO_REST) deltaMovement = deltaMovement.multiply(KEPT, NONE, KEPT)
        move(MoverType.SELF, deltaMovement)
        if (onGround()) deltaMovement = deltaMovement.multiply(ROLLS_ON, NONE, ROLLS_ON)
    }

    /**
     * Pushed off every other caught body it overlaps, so a storm caught in one pond spreads out across it
     * rather than piling into one place, and off any boat that runs into it.
     *
     * Vanilla's push between two entities, which only living things and vehicles ever start, and which
     * does nothing for two at the same spot; those are sent opposite ways along a bearing both sides
     * derive from the pair's ids. A boat's own push passes over anything floating higher than its keel, which a
     * caught body always is, so the body pushes itself off the boat instead.
     */
    private fun shoulderApart() {
        val touching = level().getEntities(this, boundingBox.inflate(BOATS_REACH)) { other ->
            val isACaughtBodyTouchingIt = other is Meteor && other.settled && other.boundingBox.intersects(boundingBox)
            isACaughtBodyTouchingIt || other is AbstractBoat
        }
        for (other in touching) {
            if (other is AbstractBoat) {
                push(other)
                continue
            }
            // Measured as vanilla's push measures it, along whichever axis they are furthest apart.
            val apart = maxOf(abs(other.x - x), abs(other.z - z))
            if (apart >= ON_TOP_OF_ONE_ANOTHER) push(other) else edgeAwayFrom(other)
        }
    }

    private fun edgeAwayFrom(other: Entity) {
        val bearing = (minOf(id, other.id) * BEARING_SALT + maxOf(id, other.id)).toDouble()
        val away = if (id < other.id) -EDGES_AWAY else EDGES_AWAY
        push(Math.cos(bearing) * away, 0.0, Math.sin(bearing) * away)
    }

    /**
     * The push up on it where it is: none in air, and in fluid **as much as it is still submerged**.
     *
     * A push that is simply on below the surface and off above it can only ever overshoot and come back,
     * which is a bob that never ends. Fading it out as the thing surfaces gives it a level to settle at —
     * where the lift and the weight cancel — and the damping does the rest.
     */
    private fun liftHere(): Double {
        val here = blockPosition()
        // The block below as well, or a body riding exactly at the line falls out of the fluid it is
        // floating in for a tick, is told to sink, and flickers between the two for ever.
        val surface = surfaceAt(here) ?: surfaceAt(here.below()) ?: return -WEIGHS
        // **Zero where the surface is level with the entity's own origin**, which is where the drawn lump
        // is centred — so it comes to rest half in and half out rather than just under (Jonah, walked).
        // Signed, so it is pulled down as readily as up and settles on the line from either side.
        return (surface - y).coerceIn(-A_WHOLE_BLOCK, A_WHOLE_BLOCK) * FLOATS
    }

    private fun surfaceAt(at: BlockPos): Double? {
        val fluid = level().getFluidState(at)
        if (fluid.isEmpty) return null
        return at.y + fluid.getHeight(level(), at).toDouble()
    }

    /**
     * A blast that hurts and throws what is near but breaks nothing, and a crater cut where it struck, shaped as the
     * land's own are. What the crater breaks drops on its floor, which is what makes a lured storm over bare rock a
     * mining rig rather than a hole (design §7.1.2); the bulk of it is held to a few piles ([MeteorCarving.letFall]).
     */
    private fun shatter(level: ServerLevel) {
        level.explode(this, null, ShortenedRays.of(blast), x, y, z, blast, false, Level.ExplosionInteraction.NONE)
        val middle = blockPosition()
        val reach = (blast * CRATER_PER_BLAST).roundToInt()
            .coerceIn(SMALLEST_CRATER, if (isStray) LARGEST_CRATER else LARGEST_STORM_CRATER)
        val carving = MeteorCarving(level, blast, StormFootprints.of(level, storm))
        val isALargeStray = isStray && size >= LARGE_BODY
        if (isALargeStray) {
            ImpactCrater.strike(level, level.random, middle, reach, A_LARGE_BODY_KEEPS, carving, mostShards = A_LARGE_BODY_KEEPS_AT_MOST)
        } else {
            ImpactCrater.strike(level, level.random, middle, reach, KEEPS_A_SHARD * size.coerceAtLeast(MeteorStorm.A_STORMS_SIZE), carving)
        }
        val floor = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, middle)
        carving.letFall(floor)
        setFiresAbout(level, middle, reach)
    }

    /** Fires on the bowl's floor, as a blast lights them, but none near its middle, where what it broke lies. */
    private fun setFiresAbout(level: ServerLevel, middle: BlockPos, reach: Int) {
        val nearest = reach * CLEAR_OF_FIRE
        for (awayX in -reach..reach) {
            for (awayZ in -reach..reach) {
                val away = sqrt((awayX * awayX + awayZ * awayZ).toDouble())
                val isOnTheFloorAwayFromTheMiddle = away in nearest..reach.toDouble()
                if (!isOnTheFloorAwayFromTheMiddle || level.random.nextInt(LIGHTS_ONE_IN) != 0) continue
                val column = BlockPos(middle.x + awayX, middle.y, middle.z + awayZ)
                if (!level.isLoaded(column)) continue
                val above = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, column)
                val canBurnThere = level.getBlockState(above).isAir && level.getBlockState(above.below()).isSolidRender
                if (canBurnThere) level.setBlockAndUpdate(above, BaseFireBlock.getState(level, above))
            }
        }
    }

    /**
     * How deep the cushion is where this landed, counted through the column it came down.
     *
     * **Both directions, because a fluid and a pad are caught differently by the same rule.** A projectile
     * has no collision with water, so a body that came down at sea flies *through* it and stops on the
     * seabed — the cushion is everything above where it stopped. A wool or honey pad is solid, so the body
     * stops at its surface and the cushion is that block and what is under it. Counting up from above the
     * impact and down from the impact itself covers the two without asking which happened.
     */
    private fun cushionAround(level: ServerLevel, at: BlockPos): Int {
        var depth = 0
        var below = at
        while (depth < CAUGHT_BY && level.getBlockState(below).`is`(CATCHES)) {
            depth++
            below = below.below()
        }
        var above = at.above()
        while (depth < CAUGHT_BY && level.getBlockState(above).`is`(CATCHES)) {
            depth++
            above = above.above()
        }
        return depth
    }

    override fun tick() {
        val level = level()
        // A caught body has stopped being a projectile: it ages, it floats, and nothing else about a
        // flight applies to it — least of all [overdue], which exists to stop one hanging in the air and
        // would otherwise quietly resolve away the very thing a player built a pond to keep.
        if (settled) {
            baseTick()
            shaking.settle()
            shoulderApart()
            bobAbout()
            return
        }
        if (level is ServerLevel) {
            if (thrownAt == NOT_YET_THROWN) thrownAt = level.gameTime
            if (overdue(level)) {
                comeDownNow(level)
                return
            }
            // **The cushion catches it, not the bed under the cushion.** This used to happen only where a
            // body struck a block, which quietly made being caught a question about the seabed you
            // eventually reached rather than about the water you were in — and a body coming in at twenty
            // blocks a tick reached that bed in a way that did not catch (Jonah, walked). Asked every tick
            // instead, so the rule is what §7.1.2 says it is: three blocks of the stuff, and you are held.
            if (cushionAround(level, blockPosition()) >= CAUGHT_BY) {
                settle(level, blockPosition())
                return
            }
            // **Through a sandfall and caught coming out** (Jonah): the sand it ploughed through bursts out of the far
            // side ahead of it, and it drops out after.
            val inSand = isInASandfall(level)
            if (inSand) throughSand = true
            if (throughSand && !inSand) {
                burstOutOfTheSand(level)
                deltaMovement = deltaMovement.scale(KEPT_COMING_OUT)
                settle(level, blockPosition())
                return
            }
        }
        super.tick()
        if (!level.isClientSide) return
        shedSparks()
    }

    /** Whether it has been inside a sandfall's column this flight, so coming out of one is noticed. */
    private var throughSand = false

    /** Whether it is inside any sandfall's column: within its half width either way, and over the ground it walks. */
    private fun isInASandfall(level: ServerLevel): Boolean {
        val around = AABB(x - WIDEST_SANDFALL, level.minY.toDouble(), z - WIDEST_SANDFALL, x + WIDEST_SANDFALL, level.maxY.toDouble(), z + WIDEST_SANDFALL)
        return level.getEntitiesOfClass(SandColumn::class.java, around).any { column ->
            val reach = column.halfWidth.toDouble()
            abs(x - column.x) <= reach && abs(z - column.z) <= reach && y >= column.y
        }
    }

    /** Sand flung out ahead along its path and up, falling where it lands, from the side of the column it left. */
    private fun burstOutOfTheSand(level: ServerLevel) {
        val heading = deltaMovement.multiply(1.0, 0.0, 1.0).normalize()
        val from = blockPosition()
        if (!level.getBlockState(from).isAir) return
        val random = level.random
        repeat(SAND_BURST) {
            val sand = FallingBlockEntity.fall(level, from, Blocks.SAND.defaultBlockState())
            sand.disableDrop()
            val speed = SAND_SLOWEST + random.nextDouble() * (SAND_FASTEST - SAND_SLOWEST)
            sand.deltaMovement = Vec3(
                heading.x * speed + (random.nextDouble() - HALF) * SAND_SPREAD,
                SAND_LIFT_LEAST + random.nextDouble() * (SAND_LIFT_MOST - SAND_LIFT_LEAST),
                heading.z * speed + (random.nextDouble() - HALF) * SAND_SPREAD,
            )
        }
        level.playSound(null, from, SoundEvents.SAND_BREAK, SoundSource.BLOCKS, SAND_BURST_VOLUME, SAND_BURST_PITCH)
    }

    /**
     * When the world was, when this was *due* — see [overdue].
     *
     * Set by the storm rather than read off the clock here, because a body whose moment went by while
     * nobody was near has to arrive already too old to fly: backdating it is the whole of that.
     */
    var thrownAt: Long = NOT_YET_THROWN

    /**
     * The sparks it sheds coming in — an accent on the drawn streak, not the streak itself.
     *
     * **Laid along where it actually went, not at where it is.** One particle a tick at these speeds is a
     * dot every ten blocks or so, which reads as a dotted line rather than as anything burning.
     *
     * **Forced past the limiter**, because the ordinary call drops anything more than thirty-two blocks
     * from the camera — which is nearly the whole of a flight that starts a hundred and fifty out.
     */
    private fun shedSparks() {
        val travelled = position().subtract(xOld, yOld, zOld)
        val steps = travelled.length().toInt().coerceAtLeast(AT_LEAST_ONE)
        for (step in 0..<steps) {
            val along = step.toDouble() / steps
            val at = position().subtract(travelled.scale(along))
            level().addParticle(EMBER, FORCED, SHOW_ANYWAY, at.x, at.y, at.z, NO_DRIFT, NO_DRIFT, NO_DRIFT)
            if (step % EVERY_FEW != NONE_LEFT) continue
            level().addParticle(ParticleTypes.END_ROD, FORCED, SHOW_ANYWAY, at.x, at.y, at.z, NO_DRIFT, NO_DRIFT, NO_DRIFT)
        }
    }

    /** How hard this one goes off, set by the storm that threw it. */
    var blast: Float = TWICE_TNT

    /** Whether it fell alone rather than in a storm, which is what lets a large one leave a cluster in its crater. */
    var isStray: Boolean = false

    /** The identity of the storm that threw it, whose craters its own digs into ([StormFootprints]). */
    var storm: Long = StormFootprints.NO_STORM

    override fun addAdditionalSaveData(output: net.minecraft.world.level.storage.ValueOutput) {
        super.addAdditionalSaveData(output)
        output.putFloat(BLAST_KEY, blast)
        output.putLong(THROWN_KEY, thrownAt)
        output.putBoolean(SETTLED_KEY, settled)
        output.putFloat(TOUGHNESS_KEY, toughness)
        output.putString(COLOUR_KEY, colour ?: MeteorStorm.OWN_COLOUR)
        output.putInt(CYCLE_KEY, cyclePeriod ?: MeteorStorm.HOLDS_STILL)
        output.putFloat(SIZE_KEY, size)
        output.putLong(STORM_KEY, storm)
        output.putBoolean(STRAY_KEY, isStray)
    }

    override fun readAdditionalSaveData(input: net.minecraft.world.level.storage.ValueInput) {
        super.readAdditionalSaveData(input)
        blast = input.getFloatOr(BLAST_KEY, TWICE_TNT)
        thrownAt = input.getLongOr(THROWN_KEY, NOT_YET_THROWN)
        settled = input.getBooleanOr(SETTLED_KEY, false)
        toughness = input.getFloatOr(TOUGHNESS_KEY, WHOLE)
        colour = input.getStringOr(COLOUR_KEY, MeteorStorm.OWN_COLOUR)
        cyclePeriod = input.getIntOr(CYCLE_KEY, MeteorStorm.HOLDS_STILL)
        size = input.getFloatOr(SIZE_KEY, MeteorStorm.A_STORMS_SIZE)
        storm = input.getLongOr(STORM_KEY, StormFootprints.NO_STORM)
        isStray = input.getBooleanOr(STRAY_KEY, false)
    }

    companion object {
        private const val FULL_GLOW = 1.0f

        private val SETTLED: EntityDataAccessor<Boolean> =
            SynchedEntityData.defineId(Meteor::class.java, EntityDataSerializers.BOOLEAN)
        private val COLOURED: EntityDataAccessor<String> =
            SynchedEntityData.defineId(Meteor::class.java, EntityDataSerializers.STRING)
        private const val COLOUR_KEY = "colour"
        private val COLOUR_CYCLE_PERIOD: EntityDataAccessor<Int> =
            SynchedEntityData.defineId(Meteor::class.java, EntityDataSerializers.INT)
        private const val CYCLE_KEY = "cycle_period"
        private val TOUGHNESS: EntityDataAccessor<Float> =
            SynchedEntityData.defineId(Meteor::class.java, EntityDataSerializers.FLOAT)
        private val SHAKING = ShakingKeys(
            ticksLeft = SynchedEntityData.defineId(Meteor::class.java, EntityDataSerializers.INT),
            strength = SynchedEntityData.defineId(Meteor::class.java, EntityDataSerializers.FLOAT),
            bearing = SynchedEntityData.defineId(Meteor::class.java, EntityDataSerializers.FLOAT),
            firstWay = SynchedEntityData.defineId(Meteor::class.java, EntityDataSerializers.INT),
        )
        private val SIZE: EntityDataAccessor<Float> =
            SynchedEntityData.defineId(Meteor::class.java, EntityDataSerializers.FLOAT)
        private const val SIZE_KEY = "size"
        private const val STORM_KEY = "storm"
        private const val STRAY_KEY = "stray"

        /** What a body is drawn as, and what its crumbs are of. */
        val ROCK: Block = AgeContent.ASTRITE_BLOCK_BLOCK

        /** Crumbs shed by a blow, and by breaking open: about vanilla's for a block hit and a block broken. */
        private const val CRUMBS_A_BLOW = 8
        private const val CRUMBS_BROKEN = 40
        private const val CRUMBS_SPREAD = 0.2
        private const val CRUMBS_SPEED = 0.05

        /** The most a level keeps lying caught at once; one caught past it comes apart for nothing. */
        const val MOST_CAUGHT = 64
        private const val NO_SHARDS = 0

        /** How far past its own box a body feels a boat, so a boat's side meets it before the boat is over it. */
        private const val BOATS_REACH = 0.2

        /** Three blocks of it, whatever it is made of — these are arriving from space. */
        const val CAUGHT_BY = 3

        /**
         * How a caught one lies: buoyed in fluid, dropping in air, and slowed either way so it settles.
         *
         * [FLOATS] is a spring toward the waterline rather than a lift against a weight, so where it
         * settles is not a balance of the two — it is exactly the line, and the line is level with the
         * entity's own origin. [WEIGHS] is only what pulls one down in air.
         */
        private const val FLOATS = 0.12
        private const val WEIGHS = 0.04
        private const val SLOWS_BY = 0.88
        private const val ROLLS_ON = 0.7

        /** Below this the bobbing is over and is stopped, rather than left to tremble. */
        private const val COME_TO_REST = 0.006

        /** Closer than this, in blocks, and vanilla's push has no direction to give two bodies. */
        private const val ON_TOP_OF_ONE_ANOTHER = 0.01

        /** What two bodies at the same spot are sent apart with — vanilla's push between neighbours. */
        private const val EDGES_AWAY = 0.05
        private const val BEARING_SALT = 31

        private const val A_WHOLE_BLOCK = 1.0
        private const val KEPT = 1.0
        private const val NONE = 0.0

        /**
         * What it takes to break one open, against `ToolMaterial.speed` — two for wood, nine for
         * netherite. So the best pickaxe does it in a blow and the worst takes five.
         */
        private const val WHOLE = 9.0f
        private const val NOTHING_LEFT = 0.0f
        private const val THE_WRONG_TOOL = 3.0f
        private const val BARE_HANDED = 1.0f

        /** How much of what it was doing the shards carry away, and how far they spread off it. */
        private const val SHARDS_KEEP = 0.4
        private const val SCATTERS_BY = 0.3
        private const val HALF = 0.5

        /** How far across the widest sandfall reaches from its middle, which bounds the search for one. */
        private const val WIDEST_SANDFALL = 8.0

        /** How much of its speed it keeps coming out of a sandfall, so it drops out just past it. */
        private const val KEPT_COMING_OUT = 0.15

        /** The sand flung out: how many blocks, how fast along its path and up, a tick, and how widely. */
        private const val SAND_BURST = 16
        private const val SAND_SLOWEST = 0.4
        private const val SAND_FASTEST = 1.0
        private const val SAND_LIFT_LEAST = 0.2
        private const val SAND_LIFT_MOST = 0.6
        private const val SAND_SPREAD = 0.6
        private const val SAND_BURST_VOLUME = 2.0f
        private const val SAND_BURST_PITCH = 0.6f

        /** Nought to two (design §7.1.2): a catch is worth something, and not always. */
        private const val MOST_SHARDS = 2
        private const val ONE_MORE = 1

        /**
         * How many extra a body may be worth on top, one roll each against how hard it lands — so the
         * most destructive meteor of an ordinary size is worth **five** (Jonah).
         *
         * Worth knowing that this multiplies with something that already scales: a fierce Age throws
         * about two and a half times the bodies as well, so the top of the ladder is roughly ten times a
         * resting Age's yield before a lure concentrates it. That is the apocalypse case and wants
         * watching rather than fixing.
         */
        private const val MOST_BESIDES = 3

        /** What will take the fall out of one: water, wool, honey. */
        val CATCHES: TagKey<Block> = TagKey.create(Registries.BLOCK, "catches_a_meteor".location())

        /** And what will not so much catch it as return it. */
        val REBOUNDS: TagKey<Block> = TagKey.create(Registries.BLOCK, "rebounds_a_meteor".location())

        /** And which of the things that catch one also hold it exactly where it landed. */
        val GRIPS: TagKey<Block> = TagKey.create(Registries.BLOCK, "grips_a_meteor".location())

        private const val ALMOST_NONE = 0.01
        private const val STRUCK = 6.0f
        /** Twice TNT — see [MeteorStorm]. Only ever used by a body somebody summoned without a storm. */
        private const val TWICE_TNT = 8.0f

        /**
         * How far a crater reaches for each degree of blast, and the least and most it may: about as wide as the hole
         * the blast itself once blew through soft ground and what stood on it.
         */
        private const val CRATER_PER_BLAST = 1.2f
        private const val SMALLEST_CRATER = 3
        private const val LARGEST_CRATER = 24

        /** The most for a storm's body, four of which may land in a second: past this, cutting one outlasts a tick. */
        private const val LARGEST_STORM_CRATER = 18

        /** How many craters of a storm's own size keep a shard on their floor: catching them is how astrite is got. */
        private const val KEEPS_A_SHARD = 1.0f / 128.0f

        /**
         * A stray at least this large against a storm's body, and how often its crater keeps a
         * cluster of astrite and how many shards at most: rarely, as the land's old craters keep theirs.
         */
        private const val LARGE_BODY = 2.0f
        private const val A_LARGE_BODY_KEEPS = 1.0f / 8.0f
        private const val A_LARGE_BODY_KEEPS_AT_MOST = 3

        /** How much of a bowl's middle no fire is lit in, as a share of its reach, and how often one is lit beyond it. */
        private const val CLEAR_OF_FIRE = 0.5
        private const val LIGHTS_ONE_IN = 3

        /**
         * A violet mote, which is the one particle in the game that takes a colour it is told.
         *
         * Redstone dust as a shape and nothing of redstone as a colour — the alternative was a bespoke
         * particle type, and that needs a texture the asset pass has not written.
         */
        private val EMBER = DustParticleOptions(AgeContent.ASTRITE_TINT, 0.9f)

        /** How far off one is still drawn, in blocks — its whole flight, and then some. */
        private const val SEEN_FROM = 320.0

        /**
         * How long one may be in the air before it is simply put on the ground, in ticks.
         *
         * A real flight is fifteen to thirty; anything past this is a body that spent the difference in an
         * unloaded chunk, and it has no business finishing that arrival in front of somebody.
         */
        private const val A_WHOLE_FLIGHT = 80

        private const val NOT_YET_THROWN = -1L
        private const val MIDDLE = 0.5

        /** Any upward movement at all counts as still bouncing rather than still falling. */
        private const val STILL_CLIMBING = 0.0

        private const val FORCED = true
        private const val SHOW_ANYWAY = true
        private const val EVERY_FEW = 4
        private const val AT_LEAST_ONE = 1
        private const val NONE_LEFT = 0
        private const val NO_DRIFT = 0.0
        private const val BLAST_KEY = "blast"
        private const val THROWN_KEY = "thrown_at"
        private const val SETTLED_KEY = "settled"
        private const val TOUGHNESS_KEY = "toughness"

        val ID: Identifier = "meteor".location()
    }
}
