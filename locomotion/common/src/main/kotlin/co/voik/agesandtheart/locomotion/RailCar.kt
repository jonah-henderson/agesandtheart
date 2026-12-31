package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.CarBodyOf
import co.voik.agesandtheart.locomotion.body.Seat
import co.voik.agesandtheart.locomotion.body.StandingCars
import co.voik.agesandtheart.locomotion.client.StandingSeen
import co.voik.agesandtheart.locomotion.ride.CarFrame
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.PoseByTick
import net.minecraft.core.BlockPos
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

    override fun defineSynchedData(builder: SynchedEntityData.Builder) {
        builder.define(LINE_ID, 0)
    }

    /** Puts it where [pose] has it, carrying with it on the server what stood in it. */
    fun hang(pose: CarPose) {
        val was = this.pose
        poseBefore = was ?: pose
        this.pose = pose
        setPos(pose.placeFromFloor())
        yRot = pose.yaw
        xRot = pose.pitch
        val level = level()
        if (level is ServerLevel && was != null) CarFrame.carryOnTheServer(this, level)
    }

    private val seatedDriving = SeatedDriving()

    override fun tick() {
        super.tick()
        MovingCarCollision.keep(this)
        if (!level().isClientSide) {
            val serverLevel = level() as? ServerLevel ?: return
            val riders = passengers.filterIsInstance<ServerPlayer>()
            if (riders.isNotEmpty() || seatedDriving.isHeedingAnyone) seatedDriving.heed(riders, lineId, body(), ::seatOf, serverLevel)
            return
        }
        solidPose()?.let(::hang)
    }

    /** The line it is the car of, as this side knows it. */
    private fun line(): RailLine? = when (val level = level()) {
        is ServerLevel -> RailLines.of(level)[lineId]
        else -> LinesSeen.line(level, lineId)
    }

    /** How it stands at [time] by its line, while it is moving; null where it is at rest, or its line is not known here. */
    fun poseWhileMovingAt(time: Double): CarPose? = line()?.takeUnless { it.isAtRest(level().gameTime.toDouble()) }?.poseAt(time)

    /** The body it is built of, as this side knows it. */
    fun body(): CarBody = line()?.let { CarBodyOf.line(level(), it) } ?: CarBody.debug(emptyList())

    /**
     * A player gets in at rest, or moves to another seat, by clicking a free seat, and the line notes the seat; or opens or
     * shuts a door on board by clicking it, whichever is nearer. Sneaking, they are offered help with it where it is stuck,
     * unless it is a panel they aim at, a click their own client spends on opening its editor.
     */
    override fun interact(player: Player, hand: InteractionHand, location: Vec3): InteractionResult {
        if (player.isSecondaryUseActive) {
            if (player is ServerPlayer) OfferRescuePayload.offer(player, lineId)
            return InteractionResult.SUCCESS
        }
        val seatClicked = if (canAddPassenger(player)) seatClicked(player) else null
        val doorClicked = doorClicked(player)?.takeIf { door -> seatClicked == null || door.second < seatClicked.second }
        if (seatClicked == null && doorClicked == null) return InteractionResult.PASS
        val level = level() as? ServerLevel ?: return InteractionResult.SUCCESS
        if (doorClicked != null) {
            val isWorked = RailLines.of(level).workDoorAt(lineId, doorClicked.first, level)
            return if (isWorked) InteractionResult.SUCCESS else InteractionResult.PASS
        }
        val seat = seatClicked?.first ?: return InteractionResult.PASS
        if (!isAtRest) return InteractionResult.PASS
        RailLines.of(level).seat(lineId, player.uuid, seat)
        val isMovingSeat = player.vehicle === this
        if (!isMovingSeat && !player.startRiding(this)) return InteractionResult.PASS
        return InteractionResult.SUCCESS
    }

    /** Whether [player] looks at a seat or a door of it they would use by clicking. */
    fun hasSomethingToUse(player: Player): Boolean = !player.isSecondaryUseActive && usedFrom(player) != null

    /** How far off, squared, what [player] would use of it by clicking is: a seat or a door, or any of its blocks where they sneak. */
    fun usedFrom(player: Player): Double? {
        if (player.isSecondaryUseActive) return blockLookedAt(player)?.second
        val seat = if (canAddPassenger(player)) seatClicked(player) else null
        return listOfNotNull(seat?.second, doorClicked(player)?.second).minOrNull()
    }

    /** The free seat [player] clicks, the nearest where their look passes through more than one, and how far, squared. */
    private fun seatClicked(player: Player): Pair<Int, Double>? {
        val here = pose ?: return null
        val seats = body().seats
        val taken = passengers.mapNotNull(::seatIndexOf).toSet()
        val eye = here.fromFloorOf(player.eyePosition)
        val reached = eye.add(here.turnedBack(player.lookAngle).scale(player.entityInteractionRange()))
        return seats.indices
            .filter { it !in taken }
            .mapNotNull { index -> seats[index].box.clip(eye, reached).orElse(null)?.let { index to it.distanceToSqr(eye) } }
            .minByOrNull { it.second }
    }

    /** The door [player] clicks, where it is the nearest of the car's blocks their look meets, and how far, squared. */
    private fun doorClicked(player: Player): Pair<BlockPos, Double>? = blockLookedAt(player)?.takeIf { it.first in body().doors }

    /** The nearest of its blocks [player]'s look meets within their reach, and how far, squared. */
    fun blockLookedAt(player: Player): Pair<BlockPos, Double>? {
        val here = pose ?: return null
        val eye = here.fromFloorOf(player.eyePosition)
        val reached = eye.add(here.turnedBack(player.lookAngle).scale(player.entityInteractionRange()))
        return body().firstMet(eye, reached)
    }

    /** The seat [passenger] sits in, where they ride it. */
    fun seatOf(passenger: Entity): Seat? = if (passenger.vehicle === this) seatIndexOf(passenger)?.let { body().seats.getOrNull(it) } else null

    /** The seat [passenger] sits in: the one the line noted, or else the first not taken. */
    private fun seatIndexOf(passenger: Entity): Int? {
        val seats = body().seats
        val noted = line()?.seatOf(passenger.uuid)?.takeIf { it in seats.indices }
        if (noted != null) return noted
        val notedForOthers = passengers.filter { it !== passenger }.mapNotNull { other -> line()?.seatOf(other.uuid) }.toSet()
        return seats.indices.firstOrNull { it !in notedForOthers }
    }

    override fun canAddPassenger(passenger: Entity): Boolean = passengers.size < body().seats.size

    /**
     * Where [passenger] is put so that their eye stays where it would be in the car standing level, wherever it leans: their
     * body stays upright in the world, so on a slope it is let down or shifted under the eye rather than the eye being carried
     * off toward the floor or a wall.
     */
    override fun getPassengerRidingPosition(passenger: Entity): Vec3 {
        val seat = seatIndexOf(passenger)?.let { body().seats[it].at } ?: return position()
        val here = pose ?: return position()
        val eyeAboveTheSeat = passenger.eyeHeight - passenger.getVehicleAttachmentPoint(this).y
        return here.placeFromFloor(seat.add(0.0, eyeAboveTheSeat, 0.0)).subtract(0.0, eyeAboveTheSeat, 0.0)
    }

    /** As big as its body, turned as it is, so that it is clicked wherever it is seen. */
    override fun makeBoundingBox(position: Vec3): AABB {
        val here = pose ?: return super.makeBoundingBox(position)
        val corners = body().corners.map(here::placeFromFloor)
        return AABB(
            corners.minOf { it.x }, corners.minOf { it.y }, corners.minOf { it.z },
            corners.maxOf { it.x }, corners.maxOf { it.y }, corners.maxOf { it.z },
        )
    }

    /**
     * Where [passenger] stands up: in the car, on its floor by their seat, where they fit. Failing that, the nearest place
     * around it with room to stand, on the platform's side at a dock: one on ground first, then one with ground a short drop
     * below, then any; and on its floor if nowhere.
     */
    override fun getDismountLocationForPassenger(passenger: LivingEntity): Vec3 {
        val here = pose ?: return position()
        val bySeat = standingPlacesBySeatOf(passenger).firstOrNull { hasRoomInTheCar(passenger, it, here) }
        if (bySeat != null) return here.placeFromFloor(bySeat)
        val exit = platformSide()
        fun isOnThePlatformSide(place: Vec3) = exit != null && place.subtract(here.placeFromFloor()).dot(exit) > 0
        val roomy = waysOutOf(bounds()).map(here::placeFromFloor).filter { hasRoom(passenger, it) }
        val around = roomy.filter(::isOnThePlatformSide) + roomy.filterNot(::isOnThePlatformSide)
        return around.firstOrNull { hasGroundWithin(passenger, it, A_STEP_DOWN) }
            ?: around.firstOrNull { hasGroundWithin(passenger, it, A_SAFE_DROP) }
            ?: around.firstOrNull()
            ?: withinOf(body()).map(here::placeFromFloor).firstOrNull { hasRoom(passenger, it) }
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
        return SettableAnchorBlock.exitSideOf(level.getBlockState(dock))?.unitVec3
    }

    private fun hasRoom(passenger: LivingEntity, feet: Vec3): Boolean = level().noCollision(passenger, bodyAt(passenger, feet, 0.0))

    /** Where in the car, from the middle of its floor, [passenger] might stand up: on the floor under their seat, then beside it. */
    private fun standingPlacesBySeatOf(passenger: LivingEntity): List<Vec3> {
        val body = body()
        val seat = seatIndexOf(passenger)?.let { body.seats.getOrNull(it) } ?: return emptyList()
        fun floorUnder(x: Double, z: Double): Double? = body.solidBoxes
            .filter { it.minX < x && x < it.maxX && it.minZ < z && z < it.maxZ && it.maxY <= seat.at.y + STANDS_UP_BY }
            .maxOfOrNull { it.maxY }
        return BESIDE_A_SEAT.mapNotNull { (across, along) ->
            val x = seat.at.x + across
            val z = seat.at.z + along
            floorUnder(x, z)?.let { Vec3(x, it, z) }
        }
    }

    /** Whether [passenger] fits standing at [feet], from the middle of the car's floor as it stands at [here]: clear of its blocks, and of the world's. */
    private fun hasRoomInTheCar(passenger: LivingEntity, feet: Vec3, here: CarPose): Boolean {
        val inTheCar = bodyAt(passenger, feet, 0.0)
        val isClearOfTheCar = body().solidBoxes.none(inTheCar::intersects)
        return isClearOfTheCar && level().noCollision(passenger, bodyAt(passenger, here.placeFromFloor(feet), 0.0))
    }

    private fun hasGroundWithin(passenger: LivingEntity, feet: Vec3, drop: Double): Boolean =
        !level().noCollision(passenger, bodyAt(passenger, feet, drop))

    /** The room [passenger] takes standing at [feet], stretched [below] further down. */
    private fun bodyAt(passenger: LivingEntity, feet: Vec3, below: Double): AABB {
        val half = passenger.bbWidth / 2.0
        val top = if (below > 0) feet.y else feet.y + passenger.bbHeight
        return AABB(feet.x - half, feet.y - below, feet.z - half, feet.x + half, top, feet.z + half)
    }

    /** Whether it is standing still. */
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

    private val poseByTick = PoseByTick()

    /** [poseByTick] brought to this client tick, or null where this client does not know its line. */
    private fun poseOnThisClient(): PoseByTick? {
        val line = line() ?: return null
        return poseByTick.also { it.bringTo(LinesSeen.clock, line::poseAt) }
    }

    /**
     * How it stands this tick for bumping into and standing on, as this side has it: on a client by its line at the ride
     * clock's time, as the player ticks, and on the server as it was last hung.
     */
    fun solidPose(): CarPose? = when (level()) {
        is ServerLevel -> pose
        else -> poseOnThisClient()?.now
    }

    /** How it stood a tick before [solidPose], as this side had it then. */
    fun solidPoseBefore(): CarPose? = when (level()) {
        is ServerLevel -> poseBefore
        else -> poseOnThisClient()?.before
    }

    private var solidBoxesFor: CarPose? = null
    private var solidBoxesThen: List<AABB>? = null
    private var solidBoxesOf: CarBody? = null

    /**
     * Its blocks as boxes in the world as it stands this tick, or null where they are not: standing as blocks, or turned other
     * than in quarter turns, as [turnedPose] says.
     */
    fun solidBoxes(): List<AABB>? {
        val here = solidPose() ?: return null
        val body = body()
        if (here == solidBoxesFor && body === solidBoxesOf) return solidBoxesThen
        val boxes = if (here.isSquare && !isStandingAsBlocks) body.solidBoxes.map(here::placeBoxFromFloor) else null
        solidBoxesFor = here
        solidBoxesOf = body
        solidBoxesThen = boxes
        return boxes
    }

    /** How it stands this tick, where it is turned so that its blocks are not boxes in the world. */
    fun turnedPose(): CarPose? = solidPose()?.takeUnless { it.isSquare || isStandingAsBlocks }

    /** Whether it can be stood in, moving in its own space: not standing as blocks, which are stood in as any are. */
    fun canBeStoodIn(): Boolean = !isStandingAsBlocks

    /** Whether it stands as blocks, which are what is clicked and stood on, as this side knows it. */
    val isStandingAsBlocks: Boolean
        get() = when (val level = level()) {
            is ServerLevel -> StandingCars.of(level)[lineId] != null
            else -> line()?.let { StandingSeen.isStanding(level, it, body()) } == true
        }

    /**
     * Clicked where it does not stand as blocks. On this client only from aboard, and there not by a player laying track or
     * building a car, but for its seats and doors: from outside it is in the way of nothing they aim at, and what they would
     * use of it is found as they click ([usedFrom]).
     */
    override fun isPickable(): Boolean {
        val isClickedPast = level().isClientSide && id != clickedAboardOnThisClient
        return canBeHitByProjectile() && !isClickedPast
    }

    override fun canBeHitByProjectile(): Boolean = !isRemoved && !isStandingAsBlocks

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
        /**
         * The entity id of the car the player of this client is aboard; null where they are in none, or hold what lays track or
         * builds a car and do not look at a seat or a door of it. Set each tick by the client.
         */
        @Volatile
        var clickedAboardOnThisClient: Int? = null

        private val LINE_ID: EntityDataAccessor<Int> = SynchedEntityData.defineId(RailCar::class.java, EntityDataSerializers.INT)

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

        /** Where in [body]'s own room a rider may stand, from its floor: beside its seats, and then its middle. */
        private fun withinOf(body: CarBody): List<Vec3> = body.seats.map { Vec3(it.at.x, 0.0, it.at.z) } + Vec3.ZERO

        /** Where beside a seat a rider may stand up, across and along, nearest first; and how far above the seat's floor may be. */
        private val BESIDE_A_SEAT = listOf(0.0 to 0.0, 1.0 to 0.0, -1.0 to 0.0, 0.0 to 1.0, 0.0 to -1.0, 1.0 to 1.0, -1.0 to 1.0, 1.0 to -1.0, -1.0 to -1.0)
        private const val STANDS_UP_BY = 0.6

        private const val A_STEP_DOWN = 1.0
        private const val A_SAFE_DROP = 3.0
    }
}
