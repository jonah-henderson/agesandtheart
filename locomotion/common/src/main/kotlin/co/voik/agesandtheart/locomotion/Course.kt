package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.ride.Pace
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Hold
import co.voik.agesandtheart.locomotion.track.Mounting
import net.minecraft.world.phys.Vec3

/**
 * A ready-made track to ride, with a car mounted as [mounting] unless asked otherwise, as its anchors: how far ahead of its
 * start each is, how far to the right and how far up.
 */
enum class Course(val key: String, val pace: Pace, val mounting: Mounting, private val stops: List<Stop>) {

    /** Out over a rise, a hard right, a dive, two quick bends and round again to finish beside where it began. */
    MAGLEV(
        "maglev", Pace.ROUGH, Mounting(Gauge.STANDARD, Hold.HANGING),
        listOf(
            Stop(0, 0, 0), Stop(24, 0, 0), Stop(64, 0, 14), Stop(94, 30, 16), Stop(94, 60, 4), Stop(70, 84, 1),
            Stop(32, 94, 5), Stop(-6, 84, 9), Stop(-32, 58, 8), Stop(-32, 26, 0), Stop(-56, 2, 0), Stop(-78, 2, 0),
        ),
    ),

    /** Long easy bends, down and then up again. */
    GONDOLA(
        "gondola", Pace.GENTLE, Mounting(Gauge.ONE_RAIL, Hold.HANGING),
        listOf(Stop(0, 0, 0), Stop(50, 0, -6), Stop(110, 40, -8), Stop(180, 60, 6), Stop(210, 60, 6)),
    ),

    /** Dead straight and level, where any unevenness of pace would show. */
    STRAIGHT("straight", Pace.ROUGH, Mounting(Gauge.ONE_RAIL, Hold.HANGING), listOf(Stop(0, 0, 0), Stop(100, 0, 0), Stop(200, 0, 0))),

    /** Down a dip, over a crest, round a bend and down a deeper one, where gravity is felt. */
    HILLS(
        "hills", Pace.ROUGH, Mounting(Gauge.STANDARD, Hold.STANDING),
        listOf(Stop(0, 0, 0), Stop(20, 0, 0), Stop(50, 0, -12), Stop(80, 0, -2), Stop(110, 20, -4), Stop(110, 50, -22), Stop(110, 80, -22)),
    ),
    ;

    private class Stop(val ahead: Int, val right: Int, val up: Int)

    /** Where each anchor goes, laid from [start] setting off [ahead], which is level. */
    fun anchorsFrom(start: Vec3, ahead: Vec3): List<Vec3> {
        val right = ahead.cross(Vec3(0.0, 1.0, 0.0))
        return stops.map { stop ->
            start.add(ahead.scale(stop.ahead.toDouble())).add(right.scale(stop.right.toDouble())).add(0.0, stop.up.toDouble(), 0.0)
        }
    }
}
