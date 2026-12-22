package co.voik.agesandtheart.locomotion.ball

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.Tracks
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import com.google.gson.JsonParser
import com.mojang.serialization.JsonOps
import net.minecraft.core.particles.BlockParticleOption
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.syncher.EntityDataAccessor
import net.minecraft.network.syncher.EntityDataSerializers
import net.minecraft.network.syncher.SynchedEntityData
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.InterpolationHandler
import net.minecraft.world.entity.PositionPath
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.phys.Vec3
import org.joml.Quaternionf
import org.joml.Vector3f

/**
 * A crystal ball rolling on gravity track ([BallRolling]). The server and each client work out where it is for themselves
 * from the roll it was last set on, so nothing follows positions sent over the network; the server sets it on a fresh roll
 * from where it is now and then, so a client arriving late has little to catch up on.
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

    /** How it is turned by rolling, and was a tick ago: what a client draws. */
    var spin = Quaternionf()
        private set
    var spinBefore = Quaternionf()
        private set

    /** Whether it has shattered as this side knows, and is drawn no more. */
    var hasShattered = false
        private set

    override fun defineSynchedData(builder: SynchedEntityData.Builder) {
        builder.define(ROLL, "")
    }

    override fun onSyncedDataUpdated(accessor: EntityDataAccessor<*>) {
        super.onSyncedDataUpdated(accessor)
        if (accessor == ROLL) replay = decoded(entityData.get(ROLL))?.let(BallRolling::Replay)
    }

    /** Sets it rolling from [at], now. */
    fun setRolling(at: BallAt) {
        val roll = Roll(at, level().gameTime)
        replay = BallRolling.Replay(roll)
        entityData.set(ROLL, encoded(roll))
        placeAt(at, networkHere())
    }

    override fun tick() {
        super.tick()
        val replay = replay ?: return discardOnTheServer()
        val network = networkHere()
        val time = level().gameTime
        val level = level()
        if (level is ServerLevel) {
            val wasNotTicked = time - lastTicked > NOT_TICKED_AFTER
            val resetFrom = if (wasNotTicked) lastTicked else time
            val isDueAFreshStart = wasNotTicked || time - replay.roll.since > RESET_AFTER
            if (isDueAFreshStart) (replay.at(network, resetFrom) as? BallStep.Rolled)?.let { setRolling(it.at) }
            lastTicked = time
        }
        when (val now = this.replay?.at(network, time) ?: return) {
            is BallStep.Rolled -> {
                spinBefore = Quaternionf(spin)
                rollOn(now.at, network)
                placeAt(now.at, network)
                if (level is ServerLevel) countStillness(now.at, level)
            }
            is BallStep.Shattered -> if (level is ServerLevel) shatter(level, now.where) else hasShattered = true
        }
    }

    private fun discardOnTheServer() {
        if (!level().isClientSide) discard()
    }

    private fun networkHere(): TrackNetwork = when (val level = level()) {
        is ServerLevel -> Tracks.of(level).network
        else -> LinesSeen.networkIn(level)
    }

    private fun placeAt(at: BallAt, network: TrackNetwork) {
        val middle = BallRolling.middleOf(network, at)
        setPos(middle.x, middle.y - RADIUS, middle.z)
    }

    /** Turns it as far as it rolled this tick, about the line square to the way it rolls and up from the track. */
    private fun rollOn(at: BallAt, network: TrackNetwork) {
        if (!level().isClientSide || at.speed == 0.0) return
        val axis = BallRolling.rightAt(network, at).reverse()
        val turned = Quaternionf().rotationAxis((at.speed / RADIUS).toFloat(), Vector3f(axis.x.toFloat(), axis.y.toFloat(), axis.z.toFloat()))
        spin = turned.mul(spin).normalize()
    }

    private fun countStillness(at: BallAt, level: ServerLevel) {
        stillFor = if (at.speed == 0.0) stillFor + 1 else 0
        if (stillFor >= STILL_TICKS) shatter(level, position().add(0.0, RADIUS, 0.0))
    }

    /** Breaks it into shards at [where], its middle. */
    fun shatter(level: ServerLevel, where: Vec3) {
        if (isRemoved) return
        level.sendParticles(SHARDS, where.x, where.y, where.z, SHARD_COUNT, SPREAD, SPREAD, SPREAD, SHARD_SPEED)
        level.playSound(null, where.x, where.y, where.z, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 1.0f, SHATTER_PITCH)
        discard()
    }

    /** Struck, it shatters. */
    override fun hurtServer(level: ServerLevel, source: DamageSource, amount: Float): Boolean {
        shatter(level, position().add(0.0, RADIUS, 0.0))
        return true
    }

    override fun isPickable(): Boolean = !isRemoved

    override fun canUsePortal(ignorePassenger: Boolean): Boolean = false

    /** Where the server has it is nothing to a client that works it out. */
    override fun createInterpolationHandler(): InterpolationHandler = object : InterpolationHandler.NoOpInterpolationHandler() {
        override fun interpolateTo(position: PositionPath?, yRot: Float, xRot: Float, hasRotation: Boolean): Boolean = replay != null
    }

    override fun addAdditionalSaveData(output: ValueOutput) {
        val now = replay?.at(networkHere(), level().gameTime) as? BallStep.Rolled ?: return
        output.store(AT_KEY, BallAt.CODEC, now.at)
    }

    /** Loaded, it rolls on from where it was saved, from now. */
    override fun readAdditionalSaveData(input: ValueInput) {
        input.read(AT_KEY, BallAt.CODEC).ifPresent(::setRolling)
    }

    companion object {
        private val ROLL: EntityDataAccessor<String> = SynchedEntityData.defineId(GravityBall::class.java, EntityDataSerializers.STRING)

        private const val AT_KEY = "rolling"

        const val RADIUS = Gauge.BALL_DIAMETER / 2

        /** How long it is rolling from one start before the server sets it on a fresh one from where it is. */
        private const val RESET_AFTER = 100L

        /** How long a gap between its ticks means it was not ticked, and stood where it was. */
        private const val NOT_TICKED_AFTER = 20L

        /** How long it may stand still before it shatters. */
        private const val STILL_TICKS = 100

        private val SHARDS = BlockParticleOption(ParticleTypes.BLOCK, Blocks.ICE.defaultBlockState())
        private const val SHARD_COUNT = 80
        private const val SPREAD = 0.6
        private const val SHARD_SPEED = 0.15
        private const val SHATTER_PITCH = 0.8f

        private fun encoded(roll: Roll): String = Roll.CODEC.encodeStart(JsonOps.INSTANCE, roll).getOrThrow().toString()

        private fun decoded(text: String): Roll? {
            if (text.isEmpty()) return null
            return Roll.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(text)).result().orElse(null)
        }
    }
}
