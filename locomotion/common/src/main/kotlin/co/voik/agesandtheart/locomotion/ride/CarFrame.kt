package co.voik.agesandtheart.locomotion.ride

import co.voik.agesandtheart.locomotion.MovingCarCollision
import co.voik.agesandtheart.locomotion.RailCar
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.Mth
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.MoverType
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import kotlin.math.abs
import kotlin.math.atan2

/** Carried on every entity by a Mixin: the car it stands in, while it does, and whether it is moving in it now. */
interface StandsInACar {
    var locomotionCar: RailCar?
    var isLocomotionMovingInCar: Boolean
}

/**
 * Whoever stands in a moving car, or on it, moves in the car's own space, where its blocks are square however the car turns
 * and leans: so they walk, jump and fall about it as on the ground, its floor down. Vanilla's movement runs unchanged, handed
 * things in the car's space at a few places:
 * - its momentum is kept in the car's axes while it is aboard, so gravity pulls toward the car's floor and a turn carries it;
 * - the way it walks is reckoned from where it looks in the car;
 * - its move is stopped by the car's blocks, in the car's space, and nothing else;
 * - and where the move puts it is turned back into the world.
 *
 * Each tick, before it moves, whoever was in a car a tick ago is carried with it, turned as it turned. A player is their own
 * client's to move, so a client carries its own player and the server everything else.
 */
object CarFrame {
    /** How far above a car's box what stands on its roof may be, and still be in it. */
    private const val ON_ITS_ROOF = 0.1
    private const val DEGREES = 180.0 / Math.PI

    /** The most a rider sunk into a car's blocks is lifted out onto them, in blocks. */
    private const val SETTLES_WITHIN = 0.5

    /** The most a car's own motion is handed to whoever steps off it, in blocks a tick; more is a car put somewhere, not moving. */
    private const val CARRIED_AT_MOST = 2.0

    /** How far beyond a car's box what was in it a tick ago may have got, to be let go of. */
    private const val LEFT_WITHIN_A_TICK = 4.0

    /** The car [entity] stands in, if any. */
    @JvmStatic
    fun carOf(entity: Entity): RailCar? = (entity as? StandsInACar)?.locomotionCar?.takeUnless { it.isRemoved }

    /** Carries the player of this client with the car they were in a tick ago, before they move for themselves. */
    @JvmStatic
    fun beforeTick(player: Player) {
        if (player.isSpectator || player.isPassenger || player.abilities.flying) {
            leave(player)
            return
        }
        val inside = MovingCarCollision.carsIn(player.level()).firstOrNull { car -> wasIn(player, car) }
        if (inside == null) leave(player) else carry(player, inside)
    }

    /** Carries everything but players that stood in [car] as it was a tick ago to where it is now, and lets go of what left it. */
    fun carryOnTheServer(car: RailCar, level: ServerLevel) {
        val before = car.solidPoseBefore() ?: return
        val bounds = car.body().bounds
        val across = Vec3(bounds.xsize, bounds.ysize, bounds.zsize).length() + LEFT_WITHIN_A_TICK
        val near = level.getEntities(car, AABB.ofSize(before.placeFromFloor(bounds.center), across, across, across)) { it !is Player }
        for (entity in near) {
            val isIn = !entity.isPassenger && !entity.noPhysics && wasIn(entity, car)
            when {
                isIn -> carry(entity, car)
                carOf(entity) === car -> leave(entity)
            }
        }
    }

    /** Whether [entity]'s feet were in [car]'s box, or on its roof, a tick ago. */
    private fun wasIn(entity: Entity, car: RailCar): Boolean {
        val before = car.solidPoseBefore() ?: return false
        if (!car.canBeStoodIn()) return false
        return car.body().bounds.expandTowards(0.0, ON_ITS_ROOF, 0.0).contains(before.fromFloorOf(entity.position()))
    }

    /** Moves [entity] with [car] from where it was a tick ago to where it is, turned as it turned; aboard from now if not already. */
    private fun carry(entity: Entity, car: RailCar) {
        val before = car.solidPoseBefore() ?: return
        val now = car.solidPose() ?: return
        val holder = entity as? StandsInACar ?: return
        if (holder.locomotionCar !== car) {
            leave(entity)
            entity.deltaMovement = before.turnedBack(entity.deltaMovement)
            holder.locomotionCar = car
        }
        entity.setPos(now.placeFromFloor(before.fromFloorOf(entity.position())))
        turnWith(entity, Mth.wrapDegrees(now.yaw - before.yaw))
        settle(entity, car, now)
    }

    /**
     * Lifts [entity] onto what of [car] it is a little sunk into, as it is on boarding a car whose floor stands a hair off the
     * blocks it was: a sweep passes through what a box starts inside, so it would fall through.
     */
    private fun settle(entity: Entity, car: RailCar, now: CarPose) {
        val feet = now.fromFloorOf(entity.position())
        val box = boxAt(entity, feet)
        val top = car.body().solidBoxes.filter(box::intersects).maxOfOrNull { it.maxY } ?: return
        val sunkBy = top - feet.y
        if (sunkBy <= 0 || sunkBy > SETTLES_WITHIN) return
        entity.setPos(now.placeFromFloor(Vec3(feet.x, top, feet.z)))
        if (entity.deltaMovement.y < 0) entity.deltaMovement = entity.deltaMovement.multiply(1.0, 0.0, 1.0)
    }

    /** [entity]'s box in its car's space, its feet at [feet]. */
    private fun boxAt(entity: Entity, feet: Vec3): AABB {
        val half = entity.bbWidth / 2.0
        return AABB(feet.x - half, feet.y, feet.z - half, feet.x + half, feet.y + entity.bbHeight, feet.z + half)
    }

    private fun turnWith(entity: Entity, degrees: Float) {
        if (degrees == 0f) return
        entity.yRot += degrees
        if (entity is LivingEntity) {
            entity.yBodyRot += degrees
            entity.yHeadRot += degrees
        }
    }

    /** No longer aboard: its momentum back in the world's axes, with the car's own motion where it stepped off. */
    private fun leave(entity: Entity) {
        val holder = entity as? StandsInACar ?: return
        val car = holder.locomotionCar ?: return
        holder.locomotionCar = null
        val axesItWasIn = car.solidPoseBefore() ?: car.pose ?: return
        entity.deltaMovement = axesItWasIn.turned(entity.deltaMovement).add(carriedBy(car, entity.position()))
    }

    /** How far [car] carried the place in it at [world] over the last tick: its own motion there, turning included. */
    private fun carriedBy(car: RailCar, world: Vec3): Vec3 {
        if (car.isRemoved) return Vec3.ZERO
        val before = car.solidPoseBefore() ?: return Vec3.ZERO
        val now = car.solidPose() ?: return Vec3.ZERO
        val inTheCar = now.fromFloorOf(world)
        val carried = now.placeFromFloor(inTheCar).subtract(before.placeFromFloor(inTheCar))
        return if (carried.length() > CARRIED_AT_MOST) Vec3.ZERO else carried
    }

    /** [push], made in the world's axes, as it is to be added to [entity]'s momentum: in its car's axes while it is aboard. */
    @JvmStatic
    fun pushedInItsAxes(entity: Entity, push: Vec3): Vec3 = poseFor(entity)?.turnedBack(push) ?: push

    /** [entity]'s momentum in the world's axes while something works on it there, as a blow does; [backInTheCar] undoes it. */
    @JvmStatic
    fun momentumInTheWorld(entity: Entity) {
        val pose = poseFor(entity) ?: return
        entity.deltaMovement = pose.turned(entity.deltaMovement)
    }

    @JvmStatic
    fun backInTheCar(entity: Entity) {
        val pose = poseFor(entity) ?: return
        entity.deltaMovement = pose.turnedBack(entity.deltaMovement)
    }

    private fun poseFor(entity: Entity): CarPose? = carOf(entity)?.solidPose()

    /** As [entity] begins a move of [type]: its own moves, aboard, are made in its car's space. */
    @JvmStatic
    fun beginMove(entity: Entity, type: MoverType) {
        val holder = entity as? StandsInACar ?: return
        val isItsOwn = type == MoverType.SELF || type == MoverType.PLAYER
        holder.isLocomotionMovingInCar = isItsOwn && poseFor(entity) != null
    }

    @JvmStatic
    fun endMove(entity: Entity) {
        (entity as? StandsInACar)?.isLocomotionMovingInCar = false
    }

    private fun isMovingInACar(entity: Entity): Boolean = (entity as? StandsInACar)?.isLocomotionMovingInCar == true

    /** How far [entity] gets of [movement], in its car's space, for its move in it; null where it is not moving in a car. */
    @JvmStatic
    fun collide(entity: Entity, movement: Vec3): Vec3? {
        if (!isMovingInACar(entity)) return null
        val car = carOf(entity) ?: return null
        val pose = car.solidPose() ?: return null
        val box = boxAt(entity, pose.fromFloorOf(entity.position()))
        return Sweep(car.body().solidShapes).collide(box, movement, entity.maxUpStep().toDouble(), entity.onGround())
    }

    /** Where [entity]'s move in its car puts it, [placed] being where vanilla would put it with the move taken as the world's. */
    @JvmStatic
    fun placed(entity: Entity, placed: Vec3): Vec3 {
        if (!isMovingInACar(entity)) return placed
        val pose = poseFor(entity) ?: return placed
        return entity.position().add(pose.turned(placed.subtract(entity.position())))
    }

    /** The way [entity] faces as its walking is reckoned, [yaw] in the world: in its car's space, aboard. */
    @JvmStatic
    fun yawForWalking(entity: Entity, yaw: Float): Float {
        val pose = poseFor(entity) ?: return yaw
        val looking = pose.turnedBack(Vec3.directionFromRotation(0f, yaw))
        return (atan2(-looking.x, looking.z) * DEGREES).toFloat()
    }

    /** Whether [entity]'s backing off an edge as it sneaks is left alone: in a car, whose floor the world cannot see. */
    @JvmStatic
    fun skipsBackingOffEdges(entity: Entity): Boolean = isMovingInACar(entity)

    /** Vanilla's sweep of a box through shapes, axis by axis with a step up, against a car's blocks in its own space alone. */
    private class Sweep(private val shapes: List<VoxelShape>) {

        fun collide(box: AABB, movement: Vec3, stepUp: Double, isOnGround: Boolean): Vec3 {
            val swept = sweep(box, movement)
            val isBlockedSideways = swept.x != movement.x || swept.z != movement.z
            val isOnSomething = isOnGround || (movement.y < 0 && swept.y != movement.y)
            if (stepUp <= 0 || !isBlockedSideways || !isOnSomething) return swept
            val up = Shapes.collide(Direction.Axis.Y, box, shapes, stepUp)
            val raised = box.move(0.0, up, 0.0)
            val across = sweep(raised, Vec3(movement.x, 0.0, movement.z))
            val moved = raised.move(across.x, 0.0, across.z)
            val down = Shapes.collide(Direction.Axis.Y, moved, shapes, -up + minOf(movement.y, 0.0))
            val stepped = Vec3(across.x, up + down, across.z)
            return if (stepped.horizontalDistanceSqr() > swept.horizontalDistanceSqr()) stepped else swept
        }

        private fun sweep(start: AABB, movement: Vec3): Vec3 {
            var box = start
            val y = if (movement.y != 0.0) Shapes.collide(Direction.Axis.Y, box, shapes, movement.y) else 0.0
            if (y != 0.0) box = box.move(0.0, y, 0.0)
            val isZFirst = abs(movement.x) < abs(movement.z)
            var z = movement.z
            if (isZFirst && z != 0.0) {
                z = Shapes.collide(Direction.Axis.Z, box, shapes, z)
                if (z != 0.0) box = box.move(0.0, 0.0, z)
            }
            var x = movement.x
            if (x != 0.0) {
                x = Shapes.collide(Direction.Axis.X, box, shapes, x)
                if (!isZFirst && x != 0.0) box = box.move(x, 0.0, 0.0)
            }
            if (!isZFirst && z != 0.0) z = Shapes.collide(Direction.Axis.Z, box, shapes, z)
            return if (x == movement.x && y == movement.y && z == movement.z) movement else Vec3(x, y, z)
        }
    }
}
