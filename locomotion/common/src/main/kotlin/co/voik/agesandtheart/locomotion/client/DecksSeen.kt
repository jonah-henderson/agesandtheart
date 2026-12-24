package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.RailLine
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import co.voik.agesandtheart.locomotion.track.Turntable
import kotlin.math.PI
import kotlin.math.atan2
import net.minecraft.core.BlockPos
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3

/**
 * Which way each turntable's deck lies on this client, worked out from the cars it sees: turning with a car being turned on
 * it, swung round to meet one on its way to it, and otherwise as the track keeps it, swinging steadily to each new way.
 */
object DecksSeen {
    /** A quarter turn in two seconds. */
    private const val SWING_PER_TICK = PI / 80

    private class Shown(var angle: Double, var at: Double)

    private class Wanted(val angle: Double, val isTurningWithACar: Boolean)

    private val shown = HashMap<BlockPos, Shown>()

    /** The angle the deck of [turntable] at [pivot] lies at, at [time], round from east toward south. */
    fun angleOf(pivot: BlockPos, turntable: Turntable, level: Level, time: Double): Double {
        val wanted = wantedOf(pivot, turntable, level, time)
        val known = shown[pivot]
        if (known == null || wanted.isTurningWithACar) {
            shown[pivot] = Shown(wanted.angle, time)
            return wanted.angle
        }
        val goal = nearestHalfTurnOf(wanted.angle, known.angle)
        val swing = SWING_PER_TICK * (time - known.at).coerceAtLeast(0.0)
        known.angle += (goal - known.angle).coerceIn(-swing, swing)
        known.at = time
        return known.angle
    }

    fun forget() = shown.clear()

    private fun wantedOf(pivot: BlockPos, turntable: Turntable, level: Level, time: Double): Wanted {
        val lines = LinesSeen.linesIn(level)
        lines.firstNotNullOfOrNull { turningOn(it, pivot, time) }?.let { return Wanted(it, isTurningWithACar = true) }
        lines.firstNotNullOfOrNull { comingTo(it, pivot, time) }?.let { return Wanted(it, isTurningWithACar = false) }
        return Wanted(angleOf(TrackNetwork.headingOf(turntable.heading)), isTurningWithACar = false)
    }

    /** The way the car on [line] lies as it is turned on the turntable at [pivot], where it is. */
    private fun turningOn(line: RailLine, pivot: BlockPos, time: Double): Double? {
        val crossing = line.crossing?.takeIf(line::isTurningOnATurntable) ?: return null
        val reached = line.legs[crossing.toLeg]
        val isOnward = crossing.toLeg > line.onLeg
        val turnsAt = if (isOnward) line.route.last() else line.route.first()
        if (turnsAt != pivot) return null
        val arriving = if (isOnward) line.track.towardAt(line.track.length) else line.track.towardAt(0.0).reverse()
        val leaving = if (isOnward) reached.track.towardAt(0.0) else reached.track.towardAt(reached.track.length).reverse()
        val from = angleOf(arriving)
        val turn = wrapped(angleOf(leaving) - from)
        return from + turn * CarPose.easedPivot(line.crossedAt(crossing, time))
    }

    /** The way the car on [line], under way, will come onto the turntable at [pivot] next, if it will. */
    private fun comingTo(line: RailLine, pivot: BlockPos, time: Double): Double? {
        if (line.bound == null && line.crossing == null) return null
        val here = line.car.distanceAt(line.track, time)
        for (legIndex in line.onLeg..line.legs.lastIndex) {
            val leg = line.legs[legIndex]
            val index = leg.route.withIndex().firstOrNull { (index, anchor) ->
                val isAhead = legIndex > line.onLeg || leg.track.distanceToPoint(index) > here
                anchor == pivot && isAhead
            }?.index ?: continue
            return angleOf(leg.track.towardAt(leg.track.distanceToPoint(index)))
        }
        return null
    }

    private fun angleOf(way: Vec3): Double = atan2(way.z, way.x)

    private fun wrapped(angle: Double): Double = Math.IEEEremainder(angle, 2 * PI)

    /** Of [angle] and the angles a half turn apart from it, which lie the same way for a deck, the nearest [near]. */
    private fun nearestHalfTurnOf(angle: Double, near: Double): Double = near + Math.IEEEremainder(angle - near, PI)
}
