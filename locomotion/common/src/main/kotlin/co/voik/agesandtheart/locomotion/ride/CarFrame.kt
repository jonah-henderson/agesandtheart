package co.voik.agesandtheart.locomotion.ride

import co.voik.agesandtheart.locomotion.LocomotionClientLook
import co.voik.agesandtheart.locomotion.MovingCarCollision
import co.voik.agesandtheart.locomotion.RailCar
import co.voik.agesandtheart.locomotion.body.CarBody
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.Mth
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.MoverType
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import org.joml.Quaterniond

/**
 * Carried on every entity by a Mixin: the car it stands in, while it does, and whether it is moving in it now; and on the
 * server, the car a player stands in, whom their own client carries.
 */
interface StandsInACar {
    var locomotionCar: RailCar?
    var isLocomotionMovingInCar: Boolean
    var locomotionCarOnItsClient: RailCar?
}

/**
 * Whoever stands in a moving car, or on it, moves in the car's own space, where its blocks are square however the car turns
 * and leans: so they walk, jump and fall about it as on the ground, its floor down. Vanilla's movement runs unchanged, handed
 * things in the car's space at a few places:
 * - its momentum is kept in the car's axes while it is aboard, so gravity pulls toward the car's floor and a turn carries it;
 * - the way it walks is reckoned from where it looks in the car;
 * - its move is stopped by the car's blocks, in the car's space, and nothing else;
 * - and where the move puts it is turned back into the world.
 * Its eyes are above its feet the way the car's up is, so they stay in the car upside down.
 *
 * Each tick, before it moves, whoever was in a car a tick ago is carried with it, turned as it turned. A player is their own
 * client's to move, so a client carries its own player and the server everything else.
 */
object CarFrame {
    /** How far above a car's box what stands on its roof may be, and still be in it. */
    private const val ON_ITS_ROOF = 0.1

    /** The most a car's own motion is handed to whoever steps off it, in blocks a tick; more is a car put somewhere, not moving. */
    private const val CARRIED_AT_MOST = 2.0

    /** How far beyond a car's box what was in it a tick ago may have got, to be let go of. */
    private const val LEFT_WITHIN_A_TICK = 4.0

    /** How far into the world's blocks someone boarding may be, in blocks, as where a platform is a hair above the car's floor. */
    private const val TOUCHED_BY_THE_WORLD = 0.05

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

    /**
     * Whether [entity] was in [car] or on its roof a tick ago: its feet in the car's box, and over some block of the car. The
     * box takes in empty corners a car's blocks leave, where it is the world's ground that holds whoever walks into one.
     */
    private fun wasIn(entity: Entity, car: RailCar): Boolean {
        val before = car.solidPoseBefore() ?: return false
        if (!car.canBeStoodIn()) return false
        val feet = before.fromFloorOf(entity.position())
        if (!car.body().bounds.expandTowards(0.0, ON_ITS_ROOF, 0.0).contains(feet)) return false
        val drop = dropToTheFloor(car.body(), feet) ?: return false
        return carOf(entity) === car || !isHeldByTheWorld(entity, before, drop)
    }

    /** How far below [feet], in the car's space, the nearest block of [body] straight under them is, less than nothing where they are a little sunk into it; null where there is none. */
    internal fun dropToTheFloor(body: CarBody, feet: Vec3): Double? = body.solidBoxes
        .filter { feet.x in it.minX..it.maxX && feet.z in it.minZ..it.maxZ && it.maxY <= feet.y + Settling.LIFTED_AT_MOST }
        .maxOfOrNull { it.maxY }
        ?.let { feet.y - it }

    /** Whether the world's blocks would stop [entity] before it fell [drop] to the floor of the car standing as [pose]: aboard, it would sink into them. */
    private fun isHeldByTheWorld(entity: Entity, pose: CarPose, drop: Double): Boolean {
        val fall = pose.turned(Vec3(0.0, -drop.coerceAtLeast(0.0), 0.0))
        val passed = entity.boundingBox.deflate(TOUCHED_BY_THE_WORLD).expandTowards(fall)
        return entity.level().getBlockCollisions(entity, passed).iterator().hasNext()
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
        val isAViewHeldToTheCar = entity is Player && entity.level().isClientSide && LocomotionClientLook.turnsView.get()
        if (isAViewHeldToTheCar) carryLook(entity, before, now) else turnWith(entity, Mth.wrapDegrees(now.yaw - before.yaw))
        settle(entity, car, now)
    }

    /**
     * Moves [entity] clear of what of [car] it is a little sunk into, as it is on boarding a car whose floor stands a hair off
     * the blocks it was: a sweep passes through what a box starts inside, so it would fall through.
     */
    private fun settle(entity: Entity, car: RailCar, now: CarPose) {
        val feet = now.fromFloorOf(entity.position())
        val out = Settling.outOf(car.body().solidBoxes, boxAt(entity, feet))
        if (out == Vec3.ZERO) return
        entity.setPos(now.placeFromFloor(feet.add(out)))
        if (out.y > 0 && entity.deltaMovement.y < 0) entity.deltaMovement = entity.deltaMovement.multiply(1.0, 0.0, 1.0)
    }

    /** [entity]'s box in its car's space, its feet at [feet]. */
    private fun boxAt(entity: Entity, feet: Vec3): AABB {
        val half = entity.bbWidth / 2.0
        return AABB(feet.x - half, feet.y, feet.z - half, feet.x + half, feet.y + entity.bbHeight, feet.z + half)
    }

    /** Turns where [entity] looks as its car turned from [before] to [now]. */
    fun carryLook(entity: Entity, before: CarPose, now: CarPose) {
        val look = LookInACar.directionOf(entity.yRot.toDouble(), entity.xRot.toDouble())
        val (yaw, pitch) = LookInACar.anglesOf(now.turned(before.turnedBack(look)), nearYaw = entity.yRot)
        entity.yRot = yaw
        entity.xRot = pitch
    }

    /** Notes on the server the car [player] stands in as their own client has it; null where they are in none. */
    fun noteStanding(player: Player, car: RailCar?) {
        (player as? StandsInACar)?.locomotionCarOnItsClient = car
    }

    private fun carAboutTheEyesOf(entity: Entity): RailCar? {
        val holder = entity as? StandsInACar ?: return null
        return (holder.locomotionCar ?: holder.locomotionCarOnItsClient)?.takeUnless { it.isRemoved || it.level() !== entity.level() }
    }

    /** How far from its feet the eye of [entity] is, as this tick has it, where it stands in a car; null where it does not. */
    @JvmStatic
    fun eyeAboveFeet(entity: Entity): Vec3? {
        val pose = carAboutTheEyesOf(entity)?.solidPose() ?: return null
        return pose.turned(Vec3(0.0, entity.eyeHeight.toDouble(), 0.0))
    }

    /** The same for an eye [height] up as it is drawn, [partialTick] of the way from the last tick to this. */
    @JvmStatic
    fun eyeAboveFeet(entity: Entity, height: Double, partialTick: Float): Vec3? {
        val car = carAboutTheEyesOf(entity) ?: return null
        val now = car.pose ?: return null
        val before = car.poseBefore ?: return null
        val up = Vec3(0.0, height, 0.0)
        return if (partialTick == 1f) now.turned(up) else CarPose.turnedAs(now, Quaterniond(before.turned).slerp(now.turned, partialTick.toDouble())).turned(up)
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
        return LookInACar.of(pose, yaw, entity.xRot).yaw.toFloat()
    }

    /** Whether [entity]'s backing off an edge as it sneaks is left alone: in a car, whose floor the world cannot see. */
    @JvmStatic
    fun skipsBackingOffEdges(entity: Entity): Boolean = isMovingInACar(entity)
}
