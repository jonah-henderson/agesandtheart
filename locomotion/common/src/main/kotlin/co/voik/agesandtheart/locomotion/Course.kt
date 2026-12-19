package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.ride.Pace
import co.voik.agesandtheart.locomotion.track.Anchor
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackStyle
import net.minecraft.world.phys.Vec3
import kotlin.math.cos
import kotlin.math.sin

/**
 * A ready-made track to ride, built as [style] unless asked otherwise, as its anchors: how far ahead of its start each is,
 * how far to the right and how far up, the way it turns from how the track set off, clockwise in degrees, and how steeply
 * it climbs.
 */
enum class Course(val key: String, val pace: Pace, val style: TrackStyle, private val stops: List<Stop>) {

    /** Out over a rise, a hard right, a dive, two quick bends and round again to finish beside where it began. */
    MAGLEV(
        "maglev", Pace.ROUGH, TrackStyle.TWO_RAILS_HANGING,
        listOf(
            Stop(0, 0, 0, 0), Stop(24, 0, 0, 0), Stop(64, 0, 14, 0), Stop(94, 30, 16, 90), Stop(94, 60, 4, 90, climbs = -15),
            Stop(70, 84, 1, 180), Stop(32, 94, 5, 180), Stop(-6, 84, 9, 180), Stop(-32, 58, 8, 270), Stop(-32, 26, 0, 270),
            Stop(-56, 2, 0, 180), Stop(-78, 2, 0, 180),
        ),
    ),

    /** Long easy bends, down and then up again. */
    GONDOLA(
        "gondola", Pace.GENTLE, TrackStyle.ONE_RAIL_HANGING,
        listOf(Stop(0, 0, 0, 0), Stop(50, 0, -6, 0), Stop(110, 40, -8, 45), Stop(180, 60, 6, 0), Stop(210, 60, 6, 0)),
    ),

    /** Dead straight and level, where any unevenness of pace would show. */
    STRAIGHT("straight", Pace.ROUGH, TrackStyle.ONE_RAIL_HANGING, listOf(Stop(0, 0, 0, 0), Stop(200, 0, 0, 0))),

    /** Down a dip, over a crest, round a bend and down a deeper one, where gravity is felt. */
    HILLS(
        "hills", Pace.ROUGH, TrackStyle.TWO_RAILS_STANDING,
        listOf(
            Stop(0, 0, 0, 0), Stop(20, 0, 0, 0), Stop(50, 0, -12, 0), Stop(80, 0, -2, 0), Stop(110, 20, -4, 90),
            Stop(110, 50, -22, 90), Stop(110, 80, -22, 90),
        ),
    ),
    ;

    private class Stop(val ahead: Int, val right: Int, val up: Int, val turned: Int, val climbs: Int = 0)

    /** The track laid from [start], setting off [ahead], which is level. */
    fun laidFrom(start: Vec3, ahead: Vec3): Track {
        val right = ahead.cross(Vec3(0.0, 1.0, 0.0))
        return Track(
            stops.map { stop ->
                val turned = Math.toRadians(stop.turned.toDouble())
                val climbs = Math.toRadians(stop.climbs.toDouble())
                val level = ahead.scale(cos(turned)).add(right.scale(sin(turned)))
                Anchor(
                    start.add(ahead.scale(stop.ahead.toDouble())).add(right.scale(stop.right.toDouble())).add(0.0, stop.up.toDouble(), 0.0),
                    level.scale(cos(climbs)).add(0.0, sin(climbs), 0.0),
                )
            },
        )
    }
}
