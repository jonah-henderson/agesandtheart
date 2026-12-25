package co.voik.agesandtheart.locomotion.ball

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.Tracks
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import co.voik.agesandtheart.content.RimeColour
import com.google.gson.JsonParser
import com.mojang.serialization.JsonOps
import net.minecraft.core.BlockPos
import net.minecraft.core.particles.BlockParticleOption
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.syncher.EntityDataAccessor
import net.minecraft.network.syncher.EntityDataSerializers
import net.minecraft.network.syncher.SynchedEntityData
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.InterpolationHandler
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.PositionPath
import net.minecraft.world.entity.vehicle.DismountHelper
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import org.joml.Quaternionf
import org.joml.Vector3f
import java.util.Optional
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sign
import kotlin.math.sin

/**
 * A crystal ball on gravity track ([BallRolling]), or the harness beneath a crystaliser harness it will form about, holding its
 * rider until it is sent. The server and each client work out where a rolling one is for themselves from the roll it was last
 * set on, so nothing follows positions sent over the network; the server sets it on a fresh roll from where it is now and
 * then, so a client arriving late has little to catch up on.
 */
class GravityBall(type: EntityType<out GravityBall>, level: Level) : Entity(type, level) {

    init {
        noPhysics = true
    }

    private var replay: BallRolling.Replay? = null

    /** How many ticks it has not moved, on the server. */
    private var stillFor = 0

    /** The game time it last ticked at, on the server, so a ball whose chunk stopped ticking rolls on from where it stopped. */
    private var lastTicked = level.gameTime

    /** Whether it is breaking, so that letting its rider go does not break it again. */
    private var isShattering = false

    /** How it is turned by rolling, and was a tick ago: what a client draws. */
    var spin = Quaternionf()
        private set
    var spinBefore = Quaternionf()
        private set

    /** The spinner holding it, if one is, and how its spider is turned now and was a tick ago: what a client draws the spider by. */
    var spunBy: BlockPos? = null
        private set
    var spiderTurn = 0.0
        private set
    var spiderTurnBefore = 0.0
        private set

    /** Whether it has shattered as this side knows, and is drawn no more. */
    var hasShattered = false
        private set

    /** The crystaliser whose harness it is, before it is formed; null once it rolls. */
    val heldBy: BlockPos? get() = entityData.get(HELD_BY).orElse(null)

    /** Whether it holds a harness, formed about a rider. */
    val hasHarness: Boolean get() = entityData.get(HAS_HARNESS)

    /** Which way its harness faces, as an angle round from east toward south, and did a tick ago: the way it last rolled. */
    var harnessFacing = 0.0
        private set
    var harnessFacingBefore = 0.0
        private set

    /** The roll it is on, once it has one. */
    val roll: Roll? get() = replay?.roll

    /** How far it is formed by its crystaliser's arm, from nothing to wholly, at [partialTicks] into this tick; null once it is. */
    fun formedAt(partialTicks: Float): Double? {
        val roll = replay?.roll?.takeIf { it.formedAt != null && it.formsFor > 0 } ?: return null
        val formed = (level().gameTime - roll.formingFrom + partialTicks.toDouble()) / roll.formsFor
        return if (formed >= 1) null else formed.coerceAtLeast(0.0)
    }

    /** The anchor of the dismount station it has come to rest at, if it has. */
    fun stationReached(): BlockPos? {
        val arrived = replay?.at(networkHere(), level().gameTime) as? BallStep.Arrived ?: return null
        return if (arrived.at.along == 0.0) arrived.at.link.from.anchor else arrived.at.link.to.anchor
    }

    /** How far it has dissolved at a dismount station, from nothing to wholly, at [partialTicks] into this tick; null short of one. */
    fun dissolvedAt(partialTicks: Float): Double? {
        val arrived = replay?.endedAt?.takeIf { replay?.at(networkHere(), level().gameTime) is BallStep.Arrived } ?: return null
        return ((level().gameTime - arrived + partialTicks.toDouble()) / DISSOLVE_TICKS).coerceIn(0.0, 1.0)
    }

    override fun defineSynchedData(builder: SynchedEntityData.Builder) {
        builder.define(ROLL, "")
        builder.define(HELD_BY, Optional.empty())
        builder.define(HAS_HARNESS, false)
        builder.define(COLOUR, "")
    }

    override fun onSyncedDataUpdated(accessor: EntityDataAccessor<*>) {
        super.onSyncedDataUpdated(accessor)
        if (accessor == ROLL) replay = decoded(entityData.get(ROLL))?.let(BallRolling::Replay)?.also(::faceAlongItsStart)
        if (accessor == HELD_BY) faceAsItsCrystaliser()
    }

    /** The colour of the rime crystal it was formed with, if any. */
    var colour: RimeColour?
        get() = entityData.get(COLOUR).let { key -> RimeColour.entries.firstOrNull { it.key == key } }
        set(value) = entityData.set(COLOUR, value?.key ?: "")

    /** Holds it as the harness beneath the crystaliser at [crystaliser], where its ball will form. */
    fun holdBeneath(crystaliser: BlockPos) {
        entityData.set(HELD_BY, Optional.of(crystaliser))
        val middle = Vec3.atBottomCenterOf(crystaliser).subtract(0.0, RADIUS, 0.0)
        setPos(middle.x, middle.y - RADIUS, middle.z)
    }

    /**
     * Sets it rolling from [at], formed about any rider in its harness: now, or where it is [formedAt] by a crystaliser, once
     * it has formed there for [formsFor] ticks and dropped onto the track for [dropsFor].
     */
    fun setRolling(at: BallAt?, formedAt: Vec3? = null, formsFor: Int = 0, dropsFor: Int = 0) {
        if (heldBy != null) entityData.set(HAS_HARNESS, passengers.isNotEmpty())
        val roll = Roll(at, level().gameTime + formsFor + dropsFor, formedAt, formsFor, dropsFor)
        replay = BallRolling.Replay(roll).also(::faceAlongItsStart)
        entityData.set(ROLL, encoded(roll))
        entityData.set(HELD_BY, Optional.empty())
        val middle = formedAt ?: at?.let { BallRolling.middleOf(networkHere(), it) } ?: return
        setPos(middle.x, middle.y - RADIUS, middle.z)
    }

    /** Its harness turned to face down the track where its roll starts, the way it will set off. */
    private fun faceAlongItsStart(replay: BallRolling.Replay) {
        val start = replay.roll.start ?: return
        val track = BallRolling.trackOf(networkHere(), start.link)
        val toward = track.towardAt(start.along)
        val down = if (toward.y > 0) toward.reverse() else toward
        harnessFacing = atan2(down.z, down.x)
        harnessFacingBefore = harnessFacing
    }

    override fun tick() {
        super.tick()
        val level = level()
        val held = heldBy
        if (held != null) {
            if (level is ServerLevel) keepHarness(level, held) else faceTheRider()
            lastTicked = level.gameTime
            return
        }
        val replay = replay ?: return discardOnTheServer()
        val network = networkHere()
        val time = level.gameTime
        if (level is ServerLevel) {
            val wasNotTicked = time - lastTicked > NOT_TICKED_AFTER
            if (!wasNotTicked) tellDetectorsPassed(level, replay.also { it.at(network, time) }.detectorsPassedInTickTo(time))
            val resetFrom = if (wasNotTicked) lastTicked else time
            val hasBegunRolling = resetFrom >= replay.roll.since
            val isDueAFreshStart = hasBegunRolling && (wasNotTicked || time - replay.roll.since > RESET_AFTER)
            val isSettling = replay.settlingAt(resetFrom) != Vec3.ZERO
            if (isDueAFreshStart && !isSettling) (replay.at(network, resetFrom) as? BallStep.Rolled)?.let { setRolling(it.at) }
            lastTicked = time
        }
        val rolling = this.replay ?: return
        spinBefore = Quaternionf(spin)
        harnessFacingBefore = harnessFacing
        val roll = rolling.roll
        val formedAt = roll.formedAt
        if (formedAt != null && time < roll.since) {
            placeWhileForming(roll, formedAt, network, time)
            stillFor = 0
            return
        }
        val now = rolling.at(network, time)
        if (level !is ServerLevel) hasShattered = now is BallStep.Shattered
        val wasSpunBy = spunBy
        spunBy = (now as? BallStep.Spinning)?.spinner
        if (now is BallStep.Spinning) {
            spiderTurnBefore = if (wasSpunBy == now.spinner) spiderTurn else now.spiderTurn
            spiderTurn = now.spiderTurn
        }
        when (now) {
            is BallStep.Rolled -> {
                rollOn(now.at, network)
                placeAt(now.at, network, rolling.settlingAt(time))
                if (level is ServerLevel) countStillness(now.at, network, level)
                if (level is ServerLevel) steerTheSwitchAhead(now.at, network, level)
            }
            is BallStep.Arrived -> {
                placeAt(now.at, network)
                val arrived = rolling.endedAt ?: time
                if (level is ServerLevel) dissolve(level, time - arrived)
            }
            is BallStep.Shattered -> if (level is ServerLevel) shatter(level, now.where)
            is BallStep.Flying -> {
                setPos(now.where.x, now.where.y - RADIUS, now.where.z)
                if (level is ServerLevel) endFlightIfItStruck(level, rolling, now, time) else noteItsFlight(level, rolling)
            }
            is BallStep.Caught -> placeAt(now.at, network)
            is BallStep.Spinning -> {
                setPos(now.where.x, now.where.y - RADIUS, now.where.z)
                if (level.isClientSide) spin = Quaternionf().rotationY(-now.turned.toFloat())
                stillFor = 0
            }
        }
        if (level is ServerLevel) shatterOnMeetingAnotherBall(level)
    }

    /** Shatters it, and every ball it meets, where its sphere touches another's; a harness waiting for its rider is no ball yet. */
    private fun shatterOnMeetingAnotherBall(level: ServerLevel) {
        if (isRemoved) return
        val middle = middle()
        fun meets(other: GravityBall): Boolean {
            val isAnotherBall = other !== this && other.heldBy == null && !other.isRemoved
            return isAnotherBall && other.middle().distanceTo(middle) < Gauge.BALL_DIAMETER - BALLS_MISS_BY
        }
        val met = level.getEntitiesOfClass(GravityBall::class.java, boundingBox.inflate(RADIUS)).filter(::meets)
        if (met.isEmpty()) return
        for (other in met) other.shatter(level, other.middle())
        shatter(level, middle)
    }

    private fun tellDetectorsPassed(level: ServerLevel, detectors: Set<BlockPos>) {
        for (cell in detectors) DetectorBlock.ballPassed(level, cell, colour, isRidden = hasHarness)
    }

    /** Shatters a flying ball not about to land on track where it meets a block, falls out of the world, or has flown too long. */
    private fun endFlightIfItStruck(level: ServerLevel, rolling: BallRolling.Replay, now: BallStep.Flying, time: Long) {
        val flight = rolling.flight ?: return
        val isAboutToLand = rolling.landing?.let { time >= it.isSafeFrom } == true
        if (isAboutToLand) return
        val hasFlownTooLong = time - flight.since > BallRolling.LONGEST_FLIGHT
        val isOutOfTheWorld = now.where.y < level.minY
        if (hasFlownTooLong || isOutOfTheWorld || meetsABlock(level, now.where)) shatter(level, now.where)
    }

    /** Remembers a flight off track, for a player placing a catch cone; one made over no track never was on any. */
    private fun noteItsFlight(level: Level, rolling: BallRolling.Replay) {
        val hasBeenOnTrack = rolling.roll.start != null
        if (hasBeenOnTrack) rolling.flight?.let { LastFlightSeen.note(level, it) }
    }

    /** An empty harness faces as the crystaliser it hangs beneath does, for a client to draw. */
    private fun faceAsItsCrystaliser() {
        val crystaliser = heldBy?.takeIf { level().isClientSide }?.let(level()::getBlockEntity) as? CrystaliserBlockEntity ?: return
        harnessFacing = crystaliser.facing()
        harnessFacingBefore = harnessFacing
    }

    /** A harness waiting beneath its crystaliser faces the way its rider looks. */
    private fun faceTheRider() {
        val rider = firstPassenger ?: return faceAsItsCrystaliser()
        val yaw = Math.toRadians(rider.yRot.toDouble())
        harnessFacingBefore = harnessFacing
        harnessFacing = turnedToward(harnessFacing, atan2(cos(yaw), -sin(yaw)))
    }

    /** A harness whose crystaliser is gone is let go of. */
    private fun keepHarness(level: ServerLevel, crystaliser: BlockPos) {
        val isStillThere = level.getBlockState(crystaliser).block is CrystaliserBlock
        if (!isStillThere) {
            isShattering = true
            ejectPassengers()
            discard()
        }
    }

    /** Held where it forms, and then falling onto the track, faster as it falls. */
    private fun placeWhileForming(roll: Roll, formedAt: Vec3, network: TrackNetwork, time: Long) {
        val dropping = time - (roll.since - roll.dropsFor)
        val fallen = if (roll.dropsFor > 0 && dropping > 0) (dropping.toDouble() / roll.dropsFor).let { it * it } else 0.0
        val landsAt = roll.start?.let { BallRolling.middleOf(network, it) } ?: formedAt
        val middle = formedAt.lerp(landsAt, fallen)
        setPos(middle.x, middle.y - RADIUS, middle.z)
    }

    private fun discardOnTheServer() {
        if (!level().isClientSide) discard()
    }

    private fun networkHere(): TrackNetwork = when (val level = level()) {
        is ServerLevel -> Tracks.of(level).network
        else -> LinesSeen.networkIn(level)
    }

    private fun placeAt(at: BallAt, network: TrackNetwork, offset: Vec3 = Vec3.ZERO) {
        val middle = BallRolling.middleOf(network, at).add(offset)
        setPos(middle.x, middle.y - RADIUS, middle.z)
    }

    /** Turns it as far as it rolled this tick, about the line square to the way it rolls and up from the track. */
    private fun rollOn(at: BallAt, network: TrackNetwork) {
        if (!level().isClientSide || at.speed == 0.0) return
        val way = BallRolling.trackOf(network, at.link).towardAt(at.along).scale(sign(at.speed))
        val isLevelEnough = way.horizontalDistanceSqr() > FACING_NEEDS
        if (isLevelEnough) harnessFacing = turnedToward(harnessFacing, atan2(way.z, way.x))
        val axis = BallRolling.rightAt(network, at).reverse()
        val turned = Quaternionf().rotationAxis((at.speed / RADIUS).toFloat(), Vector3f(axis.x.toFloat(), axis.y.toFloat(), axis.z.toFloat()))
        spin = turned.mul(spin).normalize()
    }

    /** The way its rider last steered: right where true, left where false, neither where null. */
    private var steeredBefore: Boolean? = null

    /** Sets the next switch ahead to its left branch as the rider presses left, or its right as they press right. */
    private fun steerTheSwitchAhead(at: BallAt, network: TrackNetwork, level: ServerLevel) {
        val input = (firstPassenger as? ServerPlayer)?.lastClientInput ?: return
        val steering = when {
            input.left() && !input.right() -> false
            input.right() && !input.left() -> true
            else -> null
        }
        val isNewlyPressed = steering != null && steering != steeredBefore
        steeredBefore = steering
        if (!isNewlyPressed) return
        val switch = BallRolling.switchAhead(network, at, level.gameTime) ?: return
        val isSetTheOtherWay = network.switchAt(switch)?.isThrownAt(level.gameTime) != steering
        if (isSetTheOtherWay) Tracks.of(level).throwSwitch(switch, level)
    }

    /** Where it rolls now, as this side works it out; null where it is not on track. */
    fun rolledNow(): BallAt? = (replay?.at(networkHere(), level().gameTime) as? BallStep.Rolled)?.at

    /** Counts how long it has stood still, shattering it at last; a booster holding it is waited on. */
    private fun countStillness(at: BallAt, network: TrackNetwork, level: ServerLevel) {
        val isHeldByABooster = network.boosterAt(at.link, at.along) != null
        stillFor = if (at.speed == 0.0 && !isHeldByABooster) stillFor + 1 else 0
        if (stillFor >= STILL_TICKS) shatter(level, middle())
    }

    /** Chimes as it comes to rest at a dismount station, and bursts once it has dissolved, its rider stepping off. */
    private fun dissolve(level: ServerLevel, ticksSinceArriving: Long) {
        val middle = middle()
        if (ticksSinceArriving == 0L) {
            level.playSound(null, middle.x, middle.y, middle.z, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.BLOCKS, 1.0f, ARRIVING_PITCH)
        }
        if (ticksSinceArriving % GLINT_EVERY == 0L) {
            level.sendParticles(ParticleTypes.END_ROD, middle.x, middle.y, middle.z, GLINTS, RADIUS * 0.6, RADIUS * 0.6, RADIUS * 0.6, 0.01)
        }
        if (ticksSinceArriving < DISSOLVE_TICKS) return
        isShattering = true
        ejectPassengers()
        level.sendParticles(ParticleTypes.SNOWFLAKE, middle.x, middle.y, middle.z, BURST_COUNT, SPREAD, SPREAD, SPREAD, BURST_SPEED)
        level.sendParticles(ParticleTypes.END_ROD, middle.x, middle.y, middle.z, GLINTS * 4, SPREAD, SPREAD, SPREAD, BURST_SPEED)
        level.playSound(null, middle.x, middle.y, middle.z, SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.BLOCKS, 1.0f, 1.0f)
        level.playSound(null, middle.x, middle.y, middle.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1.0f, BURST_PITCH)
        discard()
    }

    private fun middle(): Vec3 = position().add(0.0, RADIUS, 0.0)

    /** Breaks it into shards at [where], its middle, setting down its rider. */
    fun shatter(level: ServerLevel, where: Vec3) {
        if (isRemoved || isShattering) return
        isShattering = true
        ejectPassengers()
        level.sendParticles(SHARDS, where.x, where.y, where.z, SHARD_COUNT, SPREAD, SPREAD, SPREAD, SHARD_SPEED)
        level.playSound(null, where.x, where.y, where.z, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 1.0f, SHATTER_PITCH)
        discard()
    }

    /** A rider getting out of a rolling ball breaks it; out of the harness, it is let go of. */
    override fun removePassenger(passenger: Entity) {
        super.removePassenger(passenger)
        val level = level() as? ServerLevel ?: return
        if (isShattering || isRemoved) return
        if (heldBy != null) discard() else shatter(level, middle())
    }

    override fun canAddPassenger(passenger: Entity): Boolean = passengers.isEmpty() && heldBy != null

    /** Its rider sits in its middle, upright however it rolls. */
    override fun positionRider(passenger: Entity, moveFunction: MoveFunction) {
        moveFunction.accept(passenger, x, y + RIDER_FEET, z)
    }

    /** Set down at the nearest place to stand about it, nearer the ground first; where there is none, where it was. */
    override fun getDismountLocationForPassenger(passenger: LivingEntity): Vec3 {
        val middle = BlockPos.containing(middle())
        val places = SET_DOWN_AT.map(middle::offset)
        for (place in places) {
            val standing = DismountHelper.findSafeDismountLocation(passenger.type, level(), place, true)
            if (standing != null) return standing
        }
        return position()
    }

    /** Struck, it shatters; not by its own rider. */
    override fun hurtServer(level: ServerLevel, source: DamageSource, amount: Float): Boolean {
        if (source.entity?.vehicle === this || heldBy != null) return false
        shatter(level, middle())
        return true
    }

    override fun isPickable(): Boolean = !isRemoved && (heldBy == null || passengers.isEmpty())

    /** An empty harness seats whoever uses it. */
    override fun interact(player: Player, hand: InteractionHand, location: Vec3): InteractionResult {
        val isAnEmptyHarness = heldBy != null && passengers.isEmpty()
        if (!isAnEmptyHarness || player.vehicle != null) return super.interact(player, hand, location)
        if (level() !is ServerLevel) return InteractionResult.SUCCESS
        return if (seat(player)) InteractionResult.SUCCESS else InteractionResult.FAIL
    }

    /** Seats [player] in it, as a harness; false where they cannot get in. */
    fun seat(player: Player): Boolean {
        if (!player.startRiding(this)) return false
        level().playSound(null, blockPosition(), SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.BLOCKS, 1.0f, 1.0f)
        return true
    }

    override fun canUsePortal(ignorePassenger: Boolean): Boolean = false

    /** A rider logging out gets out, as they would by sneaking. */
    override fun hasExactlyOnePlayerPassenger(): Boolean = false

    /** Where the server has it is nothing to a client that works it out. */
    override fun createInterpolationHandler(): InterpolationHandler = object : InterpolationHandler.NoOpInterpolationHandler() {
        override fun interpolateTo(position: PositionPath?, yRot: Float, xRot: Float, hasRotation: Boolean): Boolean = replay != null
    }

    /** Lit as the air at its middle is, not the block its bottom dips into. */
    override fun getLightProbePosition(partialTicks: Float): Vec3 = getPosition(partialTicks).add(0.0, RADIUS, 0.0)

    /** A harness is not kept: its crystaliser makes another. */
    override fun shouldBeSaved(): Boolean = heldBy == null && super.shouldBeSaved()

    override fun addAdditionalSaveData(output: ValueOutput) {
        val now = replay?.at(networkHere(), level().gameTime) as? BallStep.Rolled ?: return
        output.store(AT_KEY, BallAt.CODEC, now.at)
        colour?.let { output.putString(COLOUR_KEY, it.key) }
    }

    /** Loaded, it rolls on from where it was saved, from now. */
    override fun readAdditionalSaveData(input: ValueInput) {
        input.read(AT_KEY, BallAt.CODEC).ifPresent(::setRolling)
        entityData.set(COLOUR, input.getStringOr(COLOUR_KEY, ""))
    }

    companion object {
        private val ROLL: EntityDataAccessor<String> = SynchedEntityData.defineId(GravityBall::class.java, EntityDataSerializers.STRING)
        private val HELD_BY: EntityDataAccessor<Optional<BlockPos>> = SynchedEntityData.defineId(GravityBall::class.java, EntityDataSerializers.OPTIONAL_BLOCK_POS)
        private val HAS_HARNESS: EntityDataAccessor<Boolean> = SynchedEntityData.defineId(GravityBall::class.java, EntityDataSerializers.BOOLEAN)
        private val COLOUR: EntityDataAccessor<String> = SynchedEntityData.defineId(GravityBall::class.java, EntityDataSerializers.STRING)
        private const val COLOUR_KEY = "colour"

        /** How level the way it rolls must be for its harness to turn along it, as the square of its level part. */
        private const val FACING_NEEDS = 0.04

        /** How much of the way to where it rolls its harness turns each tick. */
        private const val FACING_EASES_BY = 0.25

        /** [from] turned [FACING_EASES_BY] of the shorter way round toward [to], both angles in radians. */
        fun turnedToward(from: Double, to: Double): Double {
            val apart = Math.IEEEremainder(to - from, 2 * Math.PI)
            return from + apart * FACING_EASES_BY
        }

        private const val AT_KEY = "rolling"

        const val RADIUS = Gauge.BALL_DIAMETER / 2

        /** Where a rider stands as an entity, from its bottom: so they sit on the harness's chair with their head inside the sphere. */
        private const val RIDER_FEET = -0.05

        /** How long it is rolling from one start before the server sets it on a fresh one from where it is. */
        private const val RESET_AFTER = 100L

        /** How long a gap between its ticks means it was not ticked, and stood where it was. */
        private const val NOT_TICKED_AFTER = 20L

        /** How far inside a flying ball's box a block must reach to stop it. */
        private const val MISSES_BY = 0.3

        /** Whether a flying ball with its middle at [middle] meets a block of [level]'s there. */
        fun meetsABlock(level: Level, middle: Vec3): Boolean = !level.noCollision(AABB(middle, middle).inflate(RADIUS - MISSES_BY))

        /** How far two balls' spheres may overlap before they are taken to have met, so balls brushing past each other on near track are spared. */
        private const val BALLS_MISS_BY = 0.1

        /** How long it may stand still before it shatters. */
        private const val STILL_TICKS = 100

        /** How long it dissolves at a dismount station before it bursts, glinting every few ticks. */
        const val DISSOLVE_TICKS = 30L
        private const val GLINT_EVERY = 4L
        private const val GLINTS = 6
        private const val BURST_COUNT = 60
        private const val BURST_SPEED = 0.08
        private const val ARRIVING_PITCH = 1.2f
        private const val BURST_PITCH = 1.5f

        private val SHARDS = BlockParticleOption(ParticleTypes.BLOCK, Blocks.ICE.defaultBlockState())
        private const val SHARD_COUNT = 80
        private const val SPREAD = 0.6
        private const val SHARD_SPEED = 0.15
        private const val SHATTER_PITCH = 0.8f

        /** Where about its middle a rider may be set down, as offsets in blocks, nearest and lowest first. */
        private val SET_DOWN_AT: List<BlockPos> = (-2..2).flatMap { x -> (-2..2).flatMap { z -> (-2..1).map { y -> BlockPos(x, y, z) } } }
            .sortedWith(compareBy({ it.x * it.x + it.z * it.z }, { it.y }))

        private fun encoded(roll: Roll): String = Roll.CODEC.encodeStart(JsonOps.INSTANCE, roll).getOrThrow().toString()

        private fun decoded(text: String): Roll? {
            if (text.isEmpty()) return null
            return Roll.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(text)).result().orElse(null)
        }
    }
}
