package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.Holding
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.CarState
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Held
import co.voik.agesandtheart.locomotion.track.HeldBeyond
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TurnAcross
import net.minecraft.core.Direction
import kotlin.math.round

/**
 * Which way a car turns at a transfer for its bogeys to take the track beyond: pivoting on a single bogey, on the track it
 * leaves before it slides across, or on the track it reaches once it has.
 */
object TurningAcross {
    /** How far a car may slide crossing a transfer, in blocks, however far it turns. */
    const val MOST_SLID = 3.0

    /** How finely two slides are told apart, so that of two alike the smaller turn is taken. */
    private const val SLIDES_TOLD_APART_BY = 0.01

    private class Way(val beyond: HeldBeyond, val slid: Double, val turnedBy: Double)

    /**
     * How a car of [body], [leaving] its track, takes [reached], of [gauge]: the way that slides it the least, and of those
     * the one that turns it the least. Null where it is on a single bogey on neither track, or every way slides it further
     * than [MOST_SLID].
     */
    fun onto(leaving: Leaving, reached: Track, gauge: Gauge, body: CarBody): HeldBeyond? {
        val before = leaving.pose
        val runsUp = Direction.getApproximateNearest(reached.towardAt(0.0)).axis.isVertical
        fun waysTurned(holding: Holding, besideFacing: Direction?, facesOnward: Boolean): List<Way> {
            val after = CarPose.of(reached, holding, CarState(standingAt = 0.0, facesOnward = facesOnward), 0.0, besideFacing = besideFacing)
            val held = Held(holding.mounting, besideFacing)
            fun way(isBeforeItSlides: Boolean, from: CarPose, to: CarPose) = Way(
                HeldBeyond(held, TurnAcross(facesTheOtherWay = facesOnward != leaving.facesOnward, isOnTheLegBefore = isBeforeItSlides)),
                slid = from.placeFromFloor().distanceTo(to.placeFromFloor()),
                turnedBy = before.turnTo(after),
            )
            return listOfNotNull(
                way(isBeforeItSlides = true, CarPose.turnedAs(before, after.turned), after).takeIf { body.isOnASingleBogey(leaving.holding.mounting) },
                way(isBeforeItSlides = false, before, CarPose.turnedAs(after, before.turned)).takeIf { body.isOnASingleBogey(holding.mounting) },
            )
        }
        fun waysHeldBy(holding: Holding): List<Way> =
            if (runsUp) Direction.Plane.HORIZONTAL.flatMap { waysTurned(holding, it, leaving.facesOnward) }
            else listOf(true, false).flatMap { waysTurned(holding, null, it) }
        return body.holdings
            .filter { it.mounting.gauge == gauge && it.mounting.isBeside == runsUp }
            .flatMap(::waysHeldBy)
            .filter { it.slid <= MOST_SLID }
            .minWithOrNull(compareBy({ round(it.slid / SLIDES_TOLD_APART_BY) }, { it.turnedBy }))
            ?.beyond
    }
}
