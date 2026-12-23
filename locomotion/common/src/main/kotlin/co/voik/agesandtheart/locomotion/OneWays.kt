package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3

/** Which way a span set one-way by the track wrench runs. Cars never run a one-way span against its way. */
object OneWays {
    private const val LOOKED_ALONG_EVERY = 0.25

    /** The anchor at the end of [link] that [look] faces toward along the span, where it is met at [at]. */
    fun anchorFacedAlong(link: Link, network: TrackNetwork, at: Vec3, look: Vec3): BlockPos {
        val track = network.spanTrackOf(link)
        val count = (track.length / LOOKED_ALONG_EVERY).toInt().coerceAtLeast(1)
        val nearest = (0..count).map { track.length * it / count }.minBy { track.pointAt(it).distanceTo(at) }
        val runsToItsEnd = track.towardAt(nearest).dot(look) >= 0
        val end = track.pointAt(if (runsToItsEnd) track.length else 0.0)
        return listOf(link.from.anchor, link.to.anchor).minBy { network.pointOf(it).distanceTo(end) }
    }
}
