package co.voik.agesandtheart.locomotion.track

import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

/** A joint of a track as it is drawn: where its middle is, and which way is right and up there. */
open class TrackJoint(val at: Vec3, val right: Vec3, val up: Vec3)

/**
 * A length of a track's rails, ties or clamps: a square beam [thick] across from [from] to [to], lying flat to [side], drawn
 * between the joints numbered [near] and [far]. [standsAlone] where nothing carries it on past its ends.
 */
class TrackBeam(val from: Vec3, val to: Vec3, val side: Vec3, val thick: Double, val near: Int, val far: Int, val standsAlone: Boolean) {

    /** How far from [eye] a look along [look], a unit long, meets it, taken as [slack] thicker all round; null where it misses. */
    fun metAt(eye: Vec3, look: Vec3, slack: Double): Double? {
        val length = from.distanceTo(to)
        if (length < TOO_SHORT) return null
        val onward = to.subtract(from).scale(1 / length)
        val across = Track.perpendicularTo(onward, side)
        val offset = eye.subtract(from.add(to).scale(0.5))
        val halfThick = thick / 2 + slack
        var enters = 0.0
        var leaves = Double.MAX_VALUE
        for ((axis, half) in listOf(onward to length / 2 + slack, across to halfThick, across.cross(onward) to halfThick)) {
            val starts = offset.dot(axis)
            val goes = look.dot(axis)
            if (abs(goes) < TOO_SHORT) {
                if (abs(starts) > half) return null
                continue
            }
            val one = (-half - starts) / goes
            val other = (half - starts) / goes
            enters = maxOf(enters, minOf(one, other))
            leaves = minOf(leaves, maxOf(one, other))
        }
        return enters.takeIf { it <= leaves }
    }

    private companion object {
        const val TOO_SHORT = 1.0e-6
    }
}

/**
 * Track as its rails, thicker for a short way at each anchor, where they are clamped; and between two of them a tie every few
 * pieces: through them where a car hangs, beneath where one stands, and through them where no car rides yet. Gravity track
 * has a rib about its ball instead, from rail to rail around the outside. What is drawn and what is aimed at both come from here.
 */
object TrackShape {

    /** How far along [track] each of its joints is. */
    fun placesAlong(track: Track): List<Double> {
        val count = ceil(track.length / PIECE_LENGTH).toInt().coerceAtLeast(1)
        return (0..count).map { track.length * it / count }
    }

    fun jointAt(track: Track, along: Double): TrackJoint {
        val (right, up) = track.frameAt(along)
        return TrackJoint(track.pointAt(along), right, up)
    }

    /**
     * How [joint] lies where its rails are flat against a car held beside them as [mounting] holds it, facing [besideFacing] as
     * its pose does, rather than as the track's right was carried up to it.
     */
    fun facingACarBeside(joint: TrackJoint, mounting: Mounting, besideFacing: Direction?): TrackFrame {
        val toward = joint.up.cross(joint.right)
        val carUp = if (toward.y >= 0) toward else toward.reverse()
        val carFacing = Track.perpendicularTo(carUp, besideFacing?.unitVec3 ?: joint.right)
        val carRight = carFacing.cross(carUp)
        val rail = mounting.rail
        // The car's own x is its right, y its up and z its back.
        val towardTheRails = carRight.scale(rail.stepX.toDouble()).add(carUp.scale(rail.stepY.toDouble())).subtract(carFacing.scale(rail.stepZ.toDouble()))
        val across = Track.perpendicularTo(toward, toward.cross(towardTheRails))
        return TrackFrame(across, towardTheRails.reverse())
    }

    /** Every beam of the whole of a track with [joints], its rails at [gauge], ridden by a car held as [hold] if any is. */
    fun forEachBeam(joints: List<TrackJoint>, gauge: Gauge, hold: Hold?, act: (TrackBeam) -> Unit) {
        for (index in 0..<joints.lastIndex) forEachBeamOfAPiece(joints[index], joints[index + 1], index, gauge, hold, act)
        if (joints.size < 2) return
        forEachClamp(joints, 0, 1, gauge, hold, act)
        forEachClamp(joints, joints.lastIndex, joints.lastIndex - 1, gauge, hold, act)
    }

    /** The rails between the joints [from], numbered [index], and [to], the next; and the tie at the first where it has one. */
    private fun forEachBeamOfAPiece(from: TrackJoint, to: TrackJoint, index: Int, gauge: Gauge, hold: Hold?, act: (TrackBeam) -> Unit) {
        val rails = RailsDrawn.of(gauge, hold)
        for (rail in gauge.rails) {
            act(TrackBeam(rails.at(from, rail), rails.at(to, rail), from.right, gauge.thickness, index, index + 1, standsAlone = false))
        }
        val hasATie = gauge.hasTwoRails && index % PIECES_TO_A_TIE == 0
        if (!hasATie) return
        val onward = to.at.subtract(from.at).normalize()
        if (gauge.isGravity) {
            for ((start, end) in ribAbout(gauge).zipWithNext()) {
                act(TrackBeam(rails.at(from, start), rails.at(from, end), onward, TIE_THICKNESS, index, index, standsAlone = false))
            }
        } else {
            val left = from.at.subtract(from.right.scale(rails.tieHalfLength)).subtract(from.up.scale(rails.tieDrop))
            act(TrackBeam(left, left.add(from.right.scale(2 * rails.tieHalfLength)), onward, TIE_THICKNESS, index, index, standsAlone = true))
        }
    }

    private fun forEachClamp(joints: List<TrackJoint>, end: Int, next: Int, gauge: Gauge, hold: Hold?, act: (TrackBeam) -> Unit) {
        val rails = RailsDrawn.of(gauge, hold)
        val joint = joints[end]
        val inward = joints[next].at.subtract(joint.at).normalize().scale(CLAMP_HALF_LENGTH)
        for (rail in gauge.rails) {
            val clampedAt = rails.at(joint, rail)
            act(TrackBeam(clampedAt, clampedAt.add(inward), joint.right, gauge.thickness * CLAMP_THICKENS_BY, end, end, standsAlone = true))
        }
    }

    /**
     * How far from [eye] a look along [look] first meets [track]'s beams within [reach], its rails at [gauge] and ridden as
     * [mounting] and [besideFacing] say if any car rides it; null where it meets none.
     */
    fun metAt(track: Track, gauge: Gauge, mounting: Mounting?, besideFacing: Direction?, eye: Vec3, look: Vec3, reach: Double): Double? {
        val places = placesAlong(track)
        var met: Double? = null
        for (index in 0..<places.lastIndex) {
            val isNear = track.pointAt(places[index]).distanceTo(eye) < reach + ABOUT_A_JOINT
            if (!isNear) continue
            val from = jointAsRidden(track, places[index], mounting, besideFacing)
            val to = jointAsRidden(track, places[index + 1], mounting, besideFacing)
            forEachBeamOfAPiece(from, to, index, gauge, mounting?.hold) { beam ->
                val at = beam.metAt(eye, look, SLACK)
                if (at != null && at <= (met ?: reach)) met = at
            }
        }
        return met
    }

    private fun jointAsRidden(track: Track, along: Double, mounting: Mounting?, besideFacing: Direction?): TrackJoint {
        val laid = jointAt(track, along)
        if (mounting?.isBeside != true) return laid
        val (right, up) = facingACarBeside(laid, mounting, besideFacing)
        return TrackJoint(laid.at, right, up)
    }

    /**
     * The points of a gravity track's rib, a round hoop just outside its rails about the ball's middle: under the ball from
     * a little past one lower rail to a little past the other, or the whole way round where there are rails over it too.
     */
    private fun ribAbout(gauge: Gauge): List<RailSpot> = if (gauge == Gauge.CLOSED_GRAVITY) CLOSED_RIB else OPEN_RIB

    private fun ribReaching(reach: Double, gauge: Gauge): List<RailSpot> {
        val ballMiddle = Gauge.BALL_DIAMETER / 2
        val radius = ballMiddle + gauge.thickness + TIE_THICKNESS / 2
        return (0..RIB_PIECES).map { piece ->
            // Round from the bottom, as an angle off straight down.
            val angle = -reach + 2 * reach * piece / RIB_PIECES
            RailSpot(radius * sin(angle), ballMiddle - radius * cos(angle))
        }
    }

    const val TIE_THICKNESS = 0.1

    private const val PIECE_LENGTH = 1.0
    private const val PIECES_TO_A_TIE = 3

    /** How many straight pieces a gravity track's rib is drawn in, and how far round from the bottom an open track's reaches. */
    private const val RIB_PIECES = 24
    private const val OPEN_RIB_REACH = PI / 3
    private val OPEN_RIB = ribReaching(OPEN_RIB_REACH, Gauge.GRAVITY)
    private val CLOSED_RIB = ribReaching(PI, Gauge.CLOSED_GRAVITY)

    /** How far a clamp reaches along its track from the anchor, each way, and how much thicker it is than the rail. */
    private const val CLAMP_HALF_LENGTH = 0.2
    private const val CLAMP_THICKENS_BY = 1.6

    /** How much thicker than it is drawn track is to aim at, all round, so that a rail is as easily hit as a chain. */
    private const val SLACK = 0.05

    /** Further than anything of a track is from its nearest joint. */
    private const val ABOUT_A_JOINT = 3.0
}

/** How far below the track's line rails at a gauge are drawn, and their ties, for a car held one way or none. */
class RailsDrawn private constructor(val drop: Double, val tieDrop: Double, val tieHalfLength: Double) {

    /** Where [rail] is at [joint]. */
    fun at(joint: TrackJoint, rail: RailSpot): Vec3 = joint.at.add(joint.right.scale(rail.across)).subtract(joint.up.scale(drop - rail.up))

    companion object {
        private const val SLEEPER_OVERHANG = 0.3

        fun of(gauge: Gauge, hold: Hold?): RailsDrawn {
            val railsHalfApart = gauge.railsApart / 2
            // A car standing rides on top of its rails, on sleepers beneath them; one hanging is held about them.
            val isStoodOn = hold == Hold.STANDING && !gauge.isGravity
            return if (!isStoodOn) RailsDrawn(drop = 0.0, tieDrop = 0.0, tieHalfLength = railsHalfApart) else RailsDrawn(
                drop = gauge.thickness / 2,
                tieDrop = gauge.thickness + TrackShape.TIE_THICKNESS / 2,
                tieHalfLength = railsHalfApart + SLEEPER_OVERHANG,
            )
        }
    }
}
