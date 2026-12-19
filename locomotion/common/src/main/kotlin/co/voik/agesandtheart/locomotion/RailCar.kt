package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.ride.CarPose
import net.minecraft.network.syncher.EntityDataAccessor
import net.minecraft.network.syncher.EntityDataSerializers
import net.minecraft.network.syncher.SynchedEntityData
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.InterpolationHandler
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.PositionPath
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.abs

/**
 * The body of a line's car, which its riders sit in: never saved, and stood by [RailLines] wherever the car is.
 *
 * The server moves it, and each client works out for itself where it is from the line and its own steady [LinesSeen.clock],
 * so nothing follows positions sent over the network. Its riders sit still in its own space as it turns and leans.
 */
class RailCar(type: EntityType<out RailCar>, level: Level) : Entity(type, level) {

    init {
        noPhysics = true
    }

    /** The line it is the car of, or 0 until it is told. */
    var lineId: Int
        get() = entityData.get(LINE_ID)
        set(value) = entityData.set(LINE_ID, value)

    /** How it hangs now, and did a tick ago, or null before it has been hung. */
    var pose: CarPose? = null
        private set
    var poseBefore: CarPose? = null
        private set

    /** Whether the key that last worked it has been let go. */
    private var hasLetGo = true

    override fun defineSynchedData(builder: SynchedEntityData.Builder) {
        builder.define(LINE_ID, 0)
    }

    /** Puts it where [pose] has it. */
    fun hang(pose: CarPose) {
        poseBefore = this.pose ?: pose
        this.pose = pose
        setPos(pose.placeFromFloor())
        yRot = pose.yaw
        xRot = pose.pitch
    }

    override fun tick() {
        super.tick()
        if (!level().isClientSide) return
        LinesSeen.line(level(), lineId)?.let { hang(it.poseAt(LinesSeen.clock.time)) }
    }

    /** Its first rider's movement keys, until it has controls of its own: forward sends it, left or right turns it round. */
    fun heedKeys(lines: RailLines, level: ServerLevel) {
        val keys = (firstPassenger as? ServerPlayer)?.lastClientInput ?: return
        val turns = keys.left != keys.right
        if (!keys.forward && !turns) hasLetGo = true
        if (!hasLetGo) return
        val isWorked = if (keys.forward) lines.send(lineId, level) else turns && lines.turnRound(lineId, level)
        if (isWorked) hasLetGo = false
    }

    override fun interact(player: Player, hand: InteractionHand, location: Vec3): InteractionResult {
        if (player.isSecondaryUseActive || !canAddPassenger(player)) return InteractionResult.PASS
        if (!level().isClientSide && !player.startRiding(this)) return InteractionResult.PASS
        return InteractionResult.SUCCESS
    }

    override fun canAddPassenger(passenger: Entity): Boolean = passengers.size < SEATS.size

    override fun getPassengerRidingPosition(passenger: Entity): Vec3 {
        val seat = SEATS[passengers.indexOf(passenger).coerceIn(SEATS.indices)]
        return pose?.placeFromFloor(seat) ?: position()
    }

    /**
     * The nearest place around it with room to stand: one on ground first, then one with ground a short drop below, then
     * any. Where there is none, in its own room, wherever the rider fits, and on its floor if nowhere.
     */
    override fun getDismountLocationForPassenger(passenger: LivingEntity): Vec3 {
        val here = pose ?: return position()
        val around = WAYS_OUT.map(here::placeFromFloor).filter { hasRoom(passenger, it) }
        return around.firstOrNull { hasGroundWithin(passenger, it, A_STEP_DOWN) }
            ?: around.firstOrNull { hasGroundWithin(passenger, it, A_SAFE_DROP) }
            ?: around.firstOrNull()
            ?: WITHIN.map(here::placeFromFloor).firstOrNull { hasRoom(passenger, it) }
            ?: here.placeFromFloor()
    }

    private fun hasRoom(passenger: LivingEntity, feet: Vec3): Boolean = level().noCollision(passenger, bodyAt(passenger, feet, 0.0))

    private fun hasGroundWithin(passenger: LivingEntity, feet: Vec3, drop: Double): Boolean =
        !level().noCollision(passenger, bodyAt(passenger, feet, drop))

    /** The room [passenger] takes standing at [feet], stretched [below] further down. */
    private fun bodyAt(passenger: LivingEntity, feet: Vec3, below: Double): AABB {
        val half = passenger.bbWidth / 2.0
        val top = if (below > 0) feet.y else feet.y + passenger.bbHeight
        return AABB(feet.x - half, feet.y - below, feet.z - half, feet.x + half, top, feet.z + half)
    }

    /** Whether it is standing still, when alone its riders can get out. */
    val isAtRest: Boolean
        get() {
            val level = level() as? ServerLevel ?: return true
            val line = RailLines.of(level)[lineId] ?: return true
            return line.car.isAtRest(line.track, level.gameTime.toDouble())
        }

    /** Where the server has it is nothing to a client that knows its line. */
    override fun createInterpolationHandler(): InterpolationHandler = object : InterpolationHandler.NoOpInterpolationHandler() {
        override fun interpolateTo(position: PositionPath?, yRot: Float, xRot: Float, hasRotation: Boolean): Boolean = pose != null
    }

    override fun isPickable(): Boolean = !isRemoved

    override fun hurtServer(level: ServerLevel, source: DamageSource, amount: Float): Boolean = false

    override fun canUsePortal(ignorePassenger: Boolean): Boolean = false

    override fun shouldRenderAtSqrDistance(distance: Double): Boolean = true

    /** The line is what is saved. */
    override fun shouldBeSaved(): Boolean = false

    /** Vanilla takes a vehicle away with its only player when they log out, and saves it with them. This one is the line's. */
    override fun hasExactlyOnePlayerPassenger(): Boolean = false

    override fun addAdditionalSaveData(output: ValueOutput) = Unit

    override fun readAdditionalSaveData(input: ValueInput) = Unit

    companion object {
        private val LINE_ID: EntityDataAccessor<Int> = SynchedEntityData.defineId(RailCar::class.java, EntityDataSerializers.INT)

        /** Where each rider sits, from the middle of its floor, in the order they get in. */
        val SEATS: List<Vec3> = listOf(Vec3(0.0, 0.5, -0.1), Vec3(0.0, 0.5, 0.8))

        /**
         * Where a rider may be set down, from its floor, nearest first: in rings about the car's sides and ends, at its floor's
         * height and a block above and below.
         */
        private val WAYS_OUT: List<Vec3> = run {
            val rings = listOf(0.0, 1.0, 2.0)
            val heights = listOf(0.0, 1.0, -1.0)
            rings.flatMap { out ->
                val sides = listOf(-1.2, 0.0, 1.2).flatMap { along -> listOf(Vec3(1.8 + out, 0.0, along), Vec3(-1.8 - out, 0.0, along)) }
                val ends = listOf(-0.8, 0.0, 0.8).flatMap { across -> listOf(Vec3(across, 0.0, -2.4 - out), Vec3(across, 0.0, 2.4 + out)) }
                heights.flatMap { up -> (sides + ends).map { it.add(0.0, up, 0.0) } }
            }.sortedBy { it.horizontalDistance() + abs(it.y) }
        }

        /** Where in its own room a rider may stand, from its floor: its seats first. */
        private val WITHIN: List<Vec3> = SEATS.map { Vec3(it.x, 0.0, it.z) } + listOf(Vec3(0.0, 0.0, -1.0), Vec3(0.0, 0.0, 1.0))

        private const val A_STEP_DOWN = 1.0
        private const val A_SAFE_DROP = 3.0

        /** Whether [rider] sits in a car that is moving, which nobody gets out of. */
        @JvmStatic
        fun isShutIn(rider: Entity): Boolean = (rider.vehicle as? RailCar)?.isAtRest == false
    }
}
