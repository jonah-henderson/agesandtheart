package co.voik.agesandtheart.optics

import co.voik.agesandtheart.content.AgeContent
import co.voik.agesandtheart.content.LightRiding
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.syncher.EntityDataAccessor
import net.minecraft.network.syncher.EntityDataSerializers
import net.minecraft.network.syncher.SynchedEntityData
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.util.ARGB
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.InterpolationHandler
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.SteppedInterpolationHandler
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.util.Optional
import kotlin.math.abs

/**
 * Whoever rides a laser in astrite boots, as others see them: a pulse of light running along it ([LightRiding], Jonah).
 *
 * It carries them as a vehicle does, their eyes at its middle, a block a tick from the middle of one block to the middle
 * of the next ([LitWays]), so it turns corners exactly and goes wherever light fits. Where light divides it takes the way
 * nearest their look, which their client shows them ahead of time ([wayAhead]). Nothing hurts them meanwhile, and they
 * stand in no beam's way.
 *
 * Sent from a station to another ([LightStations]), it takes every turn for them and lets them out inside that one. Light
 * that goes out on the way is waited for a moment, then gone round by another lit way, and where there is none they are
 * let out at the first place with room.
 *
 * A dispersion lens throws them out of its front, the way they look within its cone ([Dispersion.throwOutOf]), and only a
 * fall lower than the lens hurts them.
 *
 * Where the light runs out they are let out of it: flung on out of an open end, set down before anything in the way. They
 * come out only where they have room, and turn back at a conduit's dead end that has none. Light that goes out under them
 * is waited for a moment, since a beam is followed again along every emitter it passes; after that they come out, at the
 * last place they could have if there is no room here.
 */
class LightPulse(type: EntityType<out LightPulse>, level: Level) : Entity(type, level) {

    init {
        noPhysics = true
    }

    /** The colour of the light it runs in, opaque. */
    var colour: Int
        get() = entityData.get(COLOUR)
        private set(value) = entityData.set(COLOUR, value)

    /** The way it is going, told to clients so its rider's view can turn with it. */
    var travelling: Direction
        get() = entityData.get(TRAVELLING)
        private set(value) = entityData.set(TRAVELLING, value)

    /** Where light next divides straight ahead and the ways on from there, as a set of bits by direction, for its rider's client. */
    private var dividesAt: Optional<BlockPos>
        get() = entityData.get(DIVIDES_AT)
        set(value) = entityData.set(DIVIDES_AT, value)
    private var waysFromThere: Int
        get() = entityData.get(WAYS_FROM_THERE)
        set(value) = entityData.set(WAYS_FROM_THERE, value)

    /** The way it last moved, kept on the client to lie along while it is still. */
    var lastMoved: Vec3 = Vec3(0.0, 1.0, 0.0)

    private var cell: BlockPos = BlockPos.ZERO

    /** Whether it has come to the middle of its first block, from the eyes of whoever it took in. */
    private var isUnderWay = false

    /** How long since it took its rider in, or was loaded with them. */
    private var ridden = 0

    private var darkFor = 0

    /** Whether the jump key has been let go since they got in, which is often by jumping. */
    private var hasLetGoOfJump = false

    /** How its rider has asked to leave, until there is room for them to. */
    private var leaving: Leaving? = null

    /** Where its rider last had room to come out, their feet. */
    private var lastRoom: Vec3? = null

    /** Where its rider is being put down. */
    private var comingOutAt: Vec3? = null

    /** The lower half of the station its rider is bound for, and the rest of the way there, or null and nothing for one who steers. */
    private var boundFor: BlockPos? = null
    private val route = ArrayDeque<Direction>()

    private enum class Leaving { JUMPING, DROPPING }

    override fun defineSynchedData(builder: SynchedEntityData.Builder) {
        builder.define(COLOUR, ARGB.opaque(AgeContent.ASTRITE_TINT))
        builder.define(TRAVELLING, Direction.NORTH)
        builder.define(DIVIDES_AT, Optional.empty())
        builder.define(WAYS_FROM_THERE, 0)
    }

    /** Through every place it was, one after another, rather than straight to the last: a corner is turned, not cut. */
    override fun createInterpolationHandler(): InterpolationHandler = SteppedInterpolationHandler.create(this)

    /** Where light next divides straight ahead, and which way whoever looks [look] would take there, or null where it does not. */
    fun wayAhead(look: Vec3): Pair<BlockPos, Direction>? {
        val at = dividesAt.orElse(null) ?: return null
        val ways = Direction.entries.filter { waysFromThere and (1 shl it.ordinal) != 0 }
        return if (ways.isEmpty()) null else at to nearest(look, ways)
    }

    private fun lookAhead(level: ServerLevel) {
        val divide = if (boundFor == null) LitWays.loaded(level).nextDivide(cell, travelling, SHOWN_WITHIN) else null
        dividesAt = Optional.ofNullable(divide?.first)
        waysFromThere = divide?.second.orEmpty().sumOf { 1 shl it.ordinal }
    }

    override fun tick() {
        super.tick()
        val level = level() as? ServerLevel ?: return
        val rider = firstPassenger as? LivingEntity
        if (rider == null || !rider.isAlive) {
            discard()
            return
        }
        ridden++
        if (!isUnderWay) {
            isUnderWay = true
            setPos(Vec3.atCenterOf(cell))
            return
        }
        heedKeys(rider)
        val room = roomFor(rider)
        if (room != null) lastRoom = room
        val wayOut = leaving
        if (wayOut != null && room != null) {
            letOut(rider, room, if (wayOut == Leaving.JUMPING) jumpedOutWith(rider) else Vec3.ZERO)
            return
        }
        val state = level.getBlockState(cell)
        val beforeTheLens = if (state.block is DispersionLensBlock) roomBefore(rider, state) else null
        if (beforeTheLens != null) {
            letOut(rider, beforeTheLens, Dispersion.throwOutOf(state, rider.lookAngle))
            rider.setIgnoreFallDamageFromCurrentImpulse(true, beforeTheLens)
            return
        }
        val station = boundFor
        if (station != null) {
            goOnToward(level, rider, station)
        } else {
            val onward = LitWays.loaded(level).onwardFrom(cell, travelling)
            if (onward.isEmpty()) runOut(level, rider, room) else goOn(level, rider, nearest(rider.lookAngle, onward))
        }
        if (!isRemoved) lookAhead(level)
    }

    /** On by the way to [station], found again where it has gone dark, or given up where there is no other. */
    private fun goOnToward(level: ServerLevel, rider: LivingEntity, station: BlockPos) {
        if (LightStationBlock.footAt(level, cell) == station) {
            letOut(rider, LightStationBlock.insideOf(station), Vec3.ZERO)
            return
        }
        if (takeNextStep(level, rider)) return
        darkFor++
        val mayComeBackOn = darkFor <= WAITS_FOR_LIGHT
        if (mayComeBackOn && route.isNotEmpty()) return
        route.clear()
        route += LightRoutes.from(level, cell, travelling, station).orEmpty()
        if (takeNextStep(level, rider) || mayComeBackOn) return
        boundFor = null
        leaving = Leaving.DROPPING
    }

    /** One block on along the [route], if light passes there. */
    private fun takeNextStep(level: ServerLevel, rider: LivingEntity): Boolean {
        val next = route.firstOrNull()?.takeIf { LitWays.loaded(level).isLit(cell, it) } ?: return false
        route.removeFirst()
        goOn(level, rider, next)
        return true
    }

    /** On into the block [toward] this one. */
    private fun goOn(level: ServerLevel, rider: LivingEntity, toward: Direction) {
        darkFor = 0
        travelling = toward
        LitWays.loaded(level).colourBetween(cell, travelling)?.let { colour = it }
        cell = cell.relative(travelling)
        setPos(Vec3.atCenterOf(cell))
        if (rider is Player) LightRiding.wearFromRiding(rider)
    }

    /** At the end of the light, or where it has gone out. */
    private fun runOut(level: ServerLevel, rider: LivingEntity, room: Vec3?) {
        darkFor++
        val isStillLit = LitWays.loaded(level).isLit(cell, travelling.opposite)
        // Whoever gets in was standing in the beam, which takes a moment to run on past where they were.
        val isSettled = ridden > WAITS_FOR_LIGHT
        val isAtAnEnd = isStillLit && isSettled
        if (!isAtAnEnd && darkFor <= WAITS_FOR_LIGHT) return
        val mayTurnBack = room == null && isStillLit
        if (mayTurnBack) {
            travelling = travelling.opposite
            return
        }
        val ahead = AABB(cell).expandTowards(travelling.unitVec3)
        val isOpenAhead = LitWays.loaded(level).mayPass(cell, travelling) && level.getEntities(this, ahead, Beam::stopsBeams).isEmpty()
        val flung = if (isOpenAhead && isStillLit) travelling.unitVec3.scale(LEAVES_AT) else Vec3.ZERO
        letOut(rider, room ?: lastRoom ?: rider.position(), flung)
    }

    private fun heedKeys(rider: LivingEntity) {
        if (leaving != null) return
        val keys = (rider as? ServerPlayer)?.lastClientInput ?: return
        if (!keys.jump) hasLetGoOfJump = true
        leaving = when {
            keys.shift || !LightRiding.wornBy(rider) -> Leaving.DROPPING
            keys.jump && hasLetGoOfJump -> Leaving.JUMPING
            else -> null
        }
    }

    /** The level way [rider]'s movement keys point, as they face, or null where they hold none. */
    private fun towardTheirKeys(rider: LivingEntity): Vec3? {
        val keys = (rider as? ServerPlayer)?.lastClientInput ?: return null
        val ahead = (if (keys.forward) 1.0 else 0.0) - (if (keys.backward) 1.0 else 0.0)
        val left = (if (keys.left) 1.0 else 0.0) - (if (keys.right) 1.0 else 0.0)
        if (ahead == 0.0 && left == 0.0) return null
        return Vec3(left, 0.0, ahead).normalize().yRot(-rider.yRot * DEGREES)
    }

    /** Jumping out keeps the light's pace, toward the movement keys or else on the way it was going. */
    private fun jumpedOutWith(rider: LivingEntity): Vec3 =
        (towardTheirKeys(rider) ?: travelling.unitVec3).scale(LEAVES_AT).add(0.0, JUMPS_AT, 0.0)

    /**
     * Where [rider] has room to come out here, their feet, or null where there is none: in this block's own column, or
     * beside it where this block is in their way. Asking to leave, they come out nearest where they point or look; let out
     * by the light, back the way they came, so a receiver sets them down before it, and on a floor if any place has one.
     * In a station, inside it.
     */
    private fun roomFor(rider: LivingEntity): Vec3? {
        LightStationBlock.footAt(level(), cell)?.let(LightStationBlock::insideOf)?.takeIf { hasRoom(rider, it) }?.let { return it }
        val isAsked = leaving != null
        val look = towardTheirKeys(rider) ?: rider.lookAngle
        fun preference(side: Direction) = if (!isAsked && side == travelling.opposite) MOST_PREFERRED else look.dot(side.unitVec3)
        val beside = Direction.Plane.HORIZONTAL.sortedByDescending(::preference).map(cell::relative)
        val isOpenHere = Beam.passes(level().getBlockState(cell), level(), cell)
        val places = (if (isOpenHere) listOf(cell) + beside else beside + cell).flatMap { column ->
            FEET_FROM_THE_BLOCK.map { Vec3(column.x + HALF, column.y + it, column.z + HALF) }
        }
        val roomy = places.filter { hasRoom(rider, it) }
        val standing = if (isAsked) null else roomy.firstOrNull { !hasRoom(rider, it.subtract(0.0, A_LITTLE_BELOW, 0.0)) }
        return standing ?: roomy.firstOrNull()
    }

    /** Where [rider] has room to be thrown from before the lens in [state] here, their feet, their eyes nearest its middle. */
    private fun roomBefore(rider: LivingEntity, state: BlockState): Vec3? {
        val before = cell.relative(state.getValue(DispersionLensBlock.FACING))
        return FEET_FROM_THE_BLOCK.map { Vec3(before.x + HALF, before.y + it, before.z + HALF) }
            .filter { hasRoom(rider, it) }
            .minByOrNull { abs(it.y + rider.eyeHeight - (before.y + HALF)) }
    }

    private fun hasRoom(rider: LivingEntity, feet: Vec3): Boolean {
        val half = rider.bbWidth / 2.0
        val body = AABB(feet.x - half, feet.y, feet.z - half, feet.x + half, feet.y + rider.bbHeight, feet.z + half)
        return level().noCollision(rider, body.deflate(WITHIN_ITS_BODY))
    }

    private fun letOut(rider: LivingEntity, feet: Vec3, moving: Vec3) {
        comingOutAt = feet
        rider.stopRiding()
        rider.deltaMovement = moving
        rider.syncVelocity = true
        rider.resetFallDistance()
        level().playSound(null, feet.x, feet.y, feet.z, SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, VOLUME, PITCH)
        if (rider is ServerPlayer) LightRiding.cameOut(rider, cell, travelling.axis)
        discard()
    }

    override fun getDismountLocationForPassenger(passenger: LivingEntity): Vec3 =
        comingOutAt ?: lastRoom ?: super.getDismountLocationForPassenger(passenger)

    /** So that whoever rides it sees from its middle. */
    override fun getPassengerRidingPosition(passenger: Entity): Vec3 =
        position().subtract(0.0, passenger.eyeHeight.toDouble(), 0.0).add(passenger.getVehicleAttachmentPoint(this))

    override fun isPickable(): Boolean = false

    override fun hurtServer(level: ServerLevel, source: DamageSource, amount: Float): Boolean = false

    override fun shouldRenderAtSqrDistance(distance: Double): Boolean {
        val seenWithin = SEEN_WITHIN * getViewScale()
        return distance < seenWithin * seenWithin
    }

    override fun addAdditionalSaveData(output: ValueOutput) {
        output.store(CELL_KEY, BlockPos.CODEC, cell)
        output.store(TRAVELLING_KEY, Direction.CODEC, travelling)
        lastRoom?.let { output.store(LAST_ROOM_KEY, Vec3.CODEC, it) }
        boundFor?.let { output.store(BOUND_FOR_KEY, BlockPos.CODEC, it) }
    }

    override fun readAdditionalSaveData(input: ValueInput) {
        cell = input.read(CELL_KEY, BlockPos.CODEC).orElse(blockPosition())
        travelling = input.read(TRAVELLING_KEY, Direction.CODEC).orElse(Direction.NORTH)
        lastRoom = input.read(LAST_ROOM_KEY, Vec3.CODEC).orElse(null)
        boundFor = input.read(BOUND_FOR_KEY, BlockPos.CODEC).orElse(null)
    }

    companion object {
        private val COLOUR: EntityDataAccessor<Int> = SynchedEntityData.defineId(LightPulse::class.java, EntityDataSerializers.INT)
        private val TRAVELLING: EntityDataAccessor<Direction> =
            SynchedEntityData.defineId(LightPulse::class.java, EntityDataSerializers.DIRECTION)
        private val DIVIDES_AT: EntityDataAccessor<Optional<BlockPos>> =
            SynchedEntityData.defineId(LightPulse::class.java, EntityDataSerializers.OPTIONAL_BLOCK_POS)
        private val WAYS_FROM_THERE: EntityDataAccessor<Int> =
            SynchedEntityData.defineId(LightPulse::class.java, EntityDataSerializers.INT)

        /** The one of [ways] whoever looks [look] goes. */
        private fun nearest(look: Vec3, ways: List<Direction>): Direction = ways.maxBy { look.dot(it.unitVec3) }

        /** How far ahead of its rider the way they would take is shown, in blocks. */
        const val SHOWN_WITHIN = 16

        /** Whether [entity] is riding light, and so is light itself. */
        @JvmStatic
        fun isLight(entity: Entity): Boolean = entity.vehicle is LightPulse

        /** Takes [rider] into the light passing through [cell], to go [travelling]. */
        fun takeIn(level: ServerLevel, rider: LivingEntity, cell: BlockPos, travelling: Direction) {
            carry(level, rider, cell, travelling)
        }

        /** Takes [rider] in at the station at [from], to be carried by [route] to the one at [to]. */
        fun send(level: ServerLevel, rider: LivingEntity, from: BlockPos, to: BlockPos, route: List<Direction>) {
            val pulse = carry(level, rider, from, route.first()) ?: return
            pulse.boundFor = to.immutable()
            pulse.route += route
        }

        private fun carry(level: ServerLevel, rider: LivingEntity, cell: BlockPos, travelling: Direction): LightPulse? {
            val pulse = AgeContent.LIGHT_PULSE.create(level, EntitySpawnReason.TRIGGERED) ?: return null
            pulse.cell = cell.immutable()
            pulse.travelling = travelling
            pulse.lastRoom = rider.position()
            pulse.snapTo(rider.eyePosition)
            level.addFreshEntity(pulse)
            rider.startRiding(pulse, true, true)
            level.playSound(null, pulse.x, pulse.y, pulse.z, SoundEvents.BEACON_POWER_SELECT, SoundSource.PLAYERS, VOLUME, PITCH)
            return pulse
        }

        private const val CELL_KEY = "cell"
        private const val TRAVELLING_KEY = "travelling"
        private const val LAST_ROOM_KEY = "last_room"
        private const val BOUND_FOR_KEY = "bound_for"

        private const val HALF = 0.5
        private const val DEGREES = (Math.PI / 180.0).toFloat()

        /** How long light that is not there is waited for, in ticks. */
        private const val WAITS_FOR_LIGHT = 10

        /** How fast whoever leaves by an open end or by jumping goes, in blocks a tick: as fast as they rode. */
        private const val LEAVES_AT = 1.0

        /** A jump's own lift. */
        private const val JUMPS_AT = 0.42

        /** Where feet may go from a block's foot, the most natural first: on its floor, a block under that, or over it. */
        private val FEET_FROM_THE_BLOCK = listOf(0.0, -1.0, 1.0)
        /** More than any look is worth. */
        private const val MOST_PREFERRED = 2.0
        private const val A_LITTLE_BELOW = 0.1
        private const val WITHIN_ITS_BODY = 1.0e-4

        private const val SEEN_WITHIN = 128.0
        private const val VOLUME = 0.5f
        private const val PITCH = 1.8f
    }
}
