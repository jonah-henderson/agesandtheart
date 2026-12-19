package co.voik.agesandtheart.locomotion.track

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.world.phys.Vec3

/** A point track passes through, the way it runs there, a unit long, and how far it is rolled to the right, in radians. */
data class TrackPoint(val at: Vec3, val toward: Vec3, val roll: Double = 0.0) {
    companion object {
        val CODEC: Codec<TrackPoint> = RecordCodecBuilder.create { instance ->
            instance.group(
                Vec3.CODEC.fieldOf("at").forGetter(TrackPoint::at),
                Vec3.CODEC.fieldOf("toward").forGetter(TrackPoint::toward),
                Codec.DOUBLE.optionalFieldOf("roll", 0.0).forGetter(TrackPoint::roll),
            ).apply(instance, ::TrackPoint)
        }
    }
}

/**
 * Track through each of [points] in turn, read by distance along the whole of it. Past either end it runs on straight,
 * for a car standing at the very end to be held by.
 */
class Track(val points: List<TrackPoint>) {

    init {
        require(points.size >= 2) { "track runs between two points at least, not ${points.size}" }
    }

    private val spans: List<Span> by lazy { points.zipWithNext(::Span) }

    /** How far along each span starts. */
    private val starts: DoubleArray by lazy { spans.runningFold(0.0) { along, span -> along + span.length }.toDoubleArray() }

    val length: Double get() = starts.last()

    /** How far along the point at [index] is. */
    fun distanceToPoint(index: Int): Double = starts[index]

    fun pointAt(distance: Double): Vec3 = when {
        distance < 0 -> points.first().run { at.add(toward.scale(distance)) }
        distance > length -> points.last().run { at.add(toward.scale(distance - length)) }
        else -> spanAt(distance).let { spans[it].pointAt(distance - starts[it]) }
    }

    /** The way it runs at [distance], a unit long. */
    fun towardAt(distance: Double): Vec3 {
        val within = distance.coerceIn(0.0, length)
        return spanAt(within).let { spans[it].towardAt(within - starts[it]) }
    }

    /** How far it is rolled to the right at [distance], in radians; as at either end past it. */
    fun rollAt(distance: Double): Double {
        val within = distance.coerceIn(0.0, length)
        return spanAt(within).let { spans[it].rollAt(within - starts[it]) }
    }

    private fun spanAt(distance: Double): Int {
        val found = starts.binarySearch(distance)
        return (if (found >= 0) found else -found - 2).coerceIn(spans.indices)
    }

    companion object {
        val CODEC: Codec<Track> = TrackPoint.CODEC.listOf(2, Int.MAX_VALUE).xmap(::Track, Track::points)
    }
}
