package co.voik.agesandtheart.locomotion.track

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.world.phys.Vec3

/** Where track is held, and the way it runs there, a unit long. */
data class Anchor(val at: Vec3, val toward: Vec3) {
    companion object {
        val CODEC: Codec<Anchor> = RecordCodecBuilder.create { instance ->
            instance.group(
                Vec3.CODEC.fieldOf("at").forGetter(Anchor::at),
                Vec3.CODEC.fieldOf("toward").forGetter(Anchor::toward),
            ).apply(instance, ::Anchor)
        }
    }
}

/**
 * Track through each of [anchors] in turn, read by distance along the whole of it. Past either end it runs on straight,
 * for a car standing at the very end to be held by.
 */
class Track(val anchors: List<Anchor>) {

    init {
        require(anchors.size >= 2) { "track runs between two anchors at least, not ${anchors.size}" }
    }

    private val spans: List<Span> by lazy { anchors.zipWithNext(::Span) }

    /** How far along each span starts. */
    private val starts: DoubleArray by lazy { spans.runningFold(0.0) { along, span -> along + span.length }.toDoubleArray() }

    val length: Double get() = starts.last()

    fun pointAt(distance: Double): Vec3 = when {
        distance < 0 -> anchors.first().run { at.add(toward.scale(distance)) }
        distance > length -> anchors.last().run { at.add(toward.scale(distance - length)) }
        else -> spanAt(distance).let { spans[it].pointAt(distance - starts[it]) }
    }

    /** The way it runs at [distance], a unit long. */
    fun towardAt(distance: Double): Vec3 {
        val within = distance.coerceIn(0.0, length)
        return spanAt(within).let { spans[it].towardAt(within - starts[it]) }
    }

    private fun spanAt(distance: Double): Int {
        val found = starts.binarySearch(distance)
        return (if (found >= 0) found else -found - 2).coerceIn(spans.indices)
    }

    companion object {
        val CODEC: Codec<Track> = Anchor.CODEC.listOf(2, Int.MAX_VALUE).xmap(::Track, Track::anchors)
    }
}
