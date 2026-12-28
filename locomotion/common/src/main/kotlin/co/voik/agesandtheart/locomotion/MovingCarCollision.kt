package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.ride.BesideACar
import co.voik.agesandtheart.locomotion.ride.CarFrame
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.RideClock
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import java.util.concurrent.ConcurrentHashMap

/**
 * The cars of each level that do not stand as blocks, and their blocks as solid to what is outside them, moving or not and at
 * any angle: what walks into one from a platform is stopped. One square to the world is boxes among the world's own, and
 * one that is not stops what moves up against it in its own space ([BesideACar]). Neither pushes what it moves into. Whoever is in or on a car moves in its own space instead
 * ([CarFrame]). A player is their own client's to move, as vanilla has it, so the server never bumps players into cars.
 */
object MovingCarCollision {
    /** How far from a car's box a player is still taken to be aboard it. */
    private const val ABOARD_WITHIN = 2.0

    /** How many ticks apart a car's places are looked at for a rider whose client has it elsewhere: close enough that none is stepped over. */
    private const val LOOKED_AT_EVERY = 2

    /** How far from a player a car may be, in blocks, and their client still have them in it. */
    private const val ABOARD_WITHIN_REACH = 160.0

    /** How far a car's blocks may stand outside its entity box, which may lag them by a tick, for it to be passed over. */
    private const val NEAR_ITS_BOX = 2.0

    private val carsIn = ConcurrentHashMap<Level, MutableSet<RailCar>>()
    private val prunedAt = ConcurrentHashMap<Level, Long>()

    /** Notes [car] as a moving car of its level, as it ticks. A client is in one level at a time, so any other it was in is let go. */
    fun keep(car: RailCar) {
        val level = car.level()
        if (level.isClientSide && !carsIn.containsKey(level)) forget(onTheClient = true)
        carsIn.computeIfAbsent(level) { ConcurrentHashMap.newKeySet() }.add(car)
    }

    /** Lets go of every level on one side, as that side leaves them. */
    fun forget(onTheClient: Boolean) {
        carsIn.keys.removeIf { it.isClientSide == onTheClient }
        prunedAt.keys.removeIf { it.isClientSide == onTheClient }
    }

    /** The cars of [level] that may be moving: those removed are let go once a tick. */
    fun carsIn(level: Level): Collection<RailCar> {
        val cars = carsIn[level] ?: return emptyList()
        val time = level.gameTime
        if (prunedAt.put(level, time) != time) {
            cars.removeIf { it.isRemoved }
            if (cars.isEmpty()) {
                carsIn.remove(level)
                prunedAt.remove(level)
            }
        }
        return cars
    }

    private fun isBumpedIntoBy(entity: Entity): Boolean {
        val isLeftToItsClient = entity is ServerPlayer
        val isInACar = CarFrame.carOf(entity) != null
        return entity !is RailCar && !entity.isPassenger && !entity.noPhysics && !isLeftToItsClient && !isInACar
    }

    /** [entity] beside each car not square to the world that it might reach moving by [movement]. */
    private fun besideTurnedCars(entity: Entity, movement: Vec3): List<BesideACar> {
        if (!isBumpedIntoBy(entity)) return emptyList()
        val cars = carsIn(entity.level()).ifEmpty { return emptyList() }
        val reach = movement.length() + entity.maxUpStep()
        val nearBox = entity.boundingBox.inflate(reach + NEAR_ITS_BOX)
        return cars.filter { it.boundingBox.intersects(nearBox) }.mapNotNull { car ->
            car.turnedPose()?.let { BesideACar(it, car.body(), entity.position(), entity.bbWidth.toDouble(), entity.bbHeight.toDouble(), reach) }
        }
    }

    /** How far of [movement] the cars not square to the world let [entity] go, before the world's own blocks are met. */
    @JvmStatic
    fun pastTurnedCars(entity: Entity, movement: Vec3): Vec3 {
        if (movement == Vec3.ZERO) return movement
        return besideTurnedCars(entity, movement).fold(movement) { left, beside -> beside.allowed(left, entity.maxUpStep().toDouble(), entity.onGround()) }
    }

    /** [movement], as the world's blocks have left it, kept from sliding along them into a car: straight up or down where it would. */
    @JvmStatic
    fun notSlidInto(entity: Entity, movement: Vec3): Vec3 {
        if (movement.horizontalDistanceSqr() == 0.0) return movement
        val isClear = besideTurnedCars(entity, movement).all { it.isClear(movement) }
        return if (isClear) movement else Vec3(0.0, movement.y, 0.0)
    }

    /** The moving cars' boxes about [box] that [entity] bumps into, beside those [found] already. */
    @JvmStatic
    fun withCarsAbout(entity: Entity, box: AABB, found: List<VoxelShape>): List<VoxelShape> {
        if (!isBumpedIntoBy(entity)) return found
        val cars = carsIn(entity.level()).ifEmpty { return found }
        val nearBox = box.inflate(NEAR_ITS_BOX)
        val bumped = cars.filter { it.boundingBox.intersects(nearBox) }.flatMap { car -> car.solidBoxes().orEmpty().filter(box::intersects) }
        return if (bumped.isEmpty()) found else found + bumped.map(Shapes::create)
    }

    /** Whether [entity] is in a moving car or on it, near enough, as the server has it: to be let off floating. */
    @JvmStatic
    fun isAboard(entity: Entity): Boolean = carAboard(entity) != null

    /** The moving car [entity] is in or on, near enough: as this side has it, or, on the server, as their client may. */
    fun carAboard(entity: Entity): RailCar? {
        val cars = carsIn(entity.level())
        return cars.firstOrNull { car -> car.solidPose()?.let { isAboard(entity, car, it) } == true }
            ?: cars.firstOrNull { car -> isAboardOnItsClient(entity, car) }
    }

    private fun isAboard(entity: Entity, car: RailCar, here: CarPose): Boolean =
        car.body().bounds.inflate(ABOARD_WITHIN).contains(here.fromFloorOf(entity.position()))

    /**
     * Whether [entity] is where [car] was a moment ago or will be in a moment. A client has a car where its own clock says, which
     * is behind the server's by the connection's delay, and ahead of it while the server runs slow.
     */
    private fun isAboardOnItsClient(entity: Entity, car: RailCar): Boolean {
        val level = entity.level() as? ServerLevel ?: return false
        if (!car.position().closerThan(entity.position(), ABOARD_WITHIN_REACH)) return false
        val furthestOut = RideClock.TOO_FAR_OUT.toInt()
        return (-furthestOut..furthestOut step LOOKED_AT_EVERY).any { ticks ->
            car.poseWhileMovingAt(level.gameTime.toDouble() + ticks)?.let { isAboard(entity, car, it) } == true
        }
    }
}
