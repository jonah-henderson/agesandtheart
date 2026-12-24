package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.ride.CarFrame
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import java.util.concurrent.ConcurrentHashMap

/**
 * The moving cars of each level, and a moving car's blocks as solid to what is outside it, while the car is square to the
 * world: what walks into one from a platform is stopped. Whoever is in or on a car moves in its own space instead
 * ([CarFrame]). A player is their own client's to move, as vanilla has it, so the server never bumps players into cars.
 */
object MovingCarCollision {
    /** How far from a car's box a player is still taken to be aboard it, by a server whose car is a moment from theirs. */
    private const val ABOARD_WITHIN = 2.0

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

    /** The moving car [entity] is in or on, near enough, as this side has it. */
    fun carAboard(entity: Entity): RailCar? = carsIn(entity.level()).firstOrNull { car ->
        val here = car.solidPose() ?: return@firstOrNull false
        car.body().bounds.inflate(ABOARD_WITHIN).contains(here.fromFloorOf(entity.position()))
    }
}
