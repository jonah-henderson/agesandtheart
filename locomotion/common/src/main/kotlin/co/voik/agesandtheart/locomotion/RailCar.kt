package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.ride.CarPose
import net.minecraft.network.syncher.EntityDataAccessor
import net.minecraft.network.syncher.EntityDataSerializers
import net.minecraft.network.syncher.SynchedEntityData
import net.minecraft.server.level.ServerLevel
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
     * The nearest place around it with room to stand, on the platform's side at a dock: one on ground first, then one with
     * ground a short drop below, then any. Where there is none, in its own room, wherever the rider fits, and on its floor if
     * nowhere.
     */
    override fun getDismountLocationForPassenger(passenger: LivingEntity): Vec3 {
        val here = pose ?: return position()
        val exit = platformSide()
        fun isOnThePlatformSide(place: Vec3) = exit != null && place.subtract(here.placeFromFloor()).dot(exit) > 0
        val roomy = waysOutOf(bounds()).map(here::placeFromFloor).filter { hasRoom(passenger, it) }
        val around = roomy.filter(::isOnThePlatformSide) + roomy.filterNot(::isOnThePlatformSide)
        return around.firstOrNull { hasGroundWithin(passenger, it, A_STEP_DOWN) }
            ?: around.firstOrNull { hasGroundWithin(passenger, it, A_SAFE_DROP) }
            ?: around.firstOrNull()
            ?: WITHIN.map(here::placeFromFloor).firstOrNull { hasRoom(passenger, it) }
            ?: here.placeFromFloor()
    }

    /** The box its body fills, from the middle of its floor. */
    private fun bounds(): AABB {
        val level = level() as? ServerLevel ?: return DEBUG_BOUNDS
        val lines = RailLines.of(level)
        return lines[lineId]?.let { lines.bodyOf(it, level).bounds } ?: DEBUG_BOUNDS
    }

    /** The way out at the dock it stands at, if it stands at one. */
    private fun platformSide(): Vec3? {
        val level = level() as? ServerLevel ?: return null
        val lines = RailLines.of(level)
        val dock = lines[lineId]?.let { lines.dockStoodAt(it, level) } ?: return null
        return DockBlock.exitSideOf(level.getBlockState(dock))?.unitVec3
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
            return line.isAtRest(level.gameTime.toDouble())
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

        private val DEBUG_BOUNDS: AABB by lazy { CarBody.debug(emptyList()).bounds }

        /** How far beyond a car's sides and ends a rider is set down, and how far apart the rings of places tried are. */
        private const val CLEAR_OF_IT = 0.4
        private val RINGS = listOf(0.0, 1.0, 2.0)
        private val HEIGHTS = listOf(0.0, 1.0, -1.0)
        private const val ALONG_A_SIDE = 3

        /**
         * Where a rider may be set down, from its floor, nearest first: in rings about the sides and ends of [bounds], its box,
         * at its floor's height and a block above and below.
         */
        private fun waysOutOf(bounds: AABB): List<Vec3> = RINGS.flatMap { out ->
            fun spread(from: Double, to: Double) = (0..<ALONG_A_SIDE).map { from + (to - from) * (it + 0.5) / ALONG_A_SIDE }
            val right = bounds.maxX + CLEAR_OF_IT + out
            val left = bounds.minX - CLEAR_OF_IT - out
            val front = bounds.minZ - CLEAR_OF_IT - out
            val back = bounds.maxZ + CLEAR_OF_IT + out
            val sides = spread(bounds.minZ, bounds.maxZ).flatMap { along -> listOf(Vec3(right, 0.0, along), Vec3(left, 0.0, along)) }
            val ends = spread(bounds.minX, bounds.maxX).flatMap { across -> listOf(Vec3(across, 0.0, front), Vec3(across, 0.0, back)) }
            HEIGHTS.flatMap { up -> (sides + ends).map { it.add(0.0, up, 0.0) } }
        }.sortedBy { it.horizontalDistance() + abs(it.y) }

        /** Where in its own room a rider may stand, from its floor: its seats first. */
        private val WITHIN: List<Vec3> = SEATS.map { Vec3(it.x, 0.0, it.z) } + listOf(Vec3(0.0, 0.0, -1.0), Vec3(0.0, 0.0, 1.0))

        private const val A_STEP_DOWN = 1.0
        private const val A_SAFE_DROP = 3.0

        /** Whether [rider] sits in a car that is moving, which nobody gets out of. */
        @JvmStatic
        fun isShutIn(rider: Entity): Boolean = (rider.vehicle as? RailCar)?.isAtRest == false
    }
}
