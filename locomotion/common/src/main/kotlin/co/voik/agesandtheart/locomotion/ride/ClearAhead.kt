package co.voik.agesandtheart.locomotion.ride

import co.voik.agesandtheart.locomotion.track.Track
import net.minecraft.core.SectionPos
import net.minecraft.server.level.ServerLevel

/**
 * The way ahead of a car last found clear of blocks, on [journey] up to [to], with the chunk sections its room was looked
 * for in and how far along each was looked in, as of [foundAt]: trusted, past the car, until a block changes in one of them.
 */
class ClearAhead private constructor(
    private val journey: Journey,
    private val track: Track,
    private val car: CarOnTrack,
    private val lockAlong: LockAlong?,
    private val to: Double,
    private val sectionsMet: Map<Long, CarRoom.SectionMet>,
    private val foundAt: Long,
) {
    private val isOnward = journey.isOnward

    fun isFor(journey: Journey, track: Track, car: CarOnTrack, lockAlong: LockAlong?): Boolean =
        journey == this.journey && track === this.track && car == this.car && lockAlong == this.lockAlong

    /** How far the way is still clear: [to], or short of it, where the first section a block has changed in was first looked in. */
    fun clearTo(level: ServerLevel): Double {
        val firstChanged = sectionsMet.filter { (section, _) -> hasChangedSince(section, level) }.values.map { it.first }
        if (firstChanged.isEmpty()) return to
        return if (isOnward) firstChanged.min() else firstChanged.max()
    }

    private fun hasChangedSince(section: Long, level: ServerLevel): Boolean {
        val chunk = level.chunkSource.getChunkNow(SectionPos.x(section), SectionPos.z(section)) as? SectionsChangedAt ?: return true
        val index = level.getSectionIndexFromSectionY(SectionPos.y(section))
        return chunk.`agesandtheart_locomotion$sectionChangedAt`(index) >= foundAt
    }

    companion object {
        /**
         * The way found clear from [here] to [lookedTo] at [time]: [kept]'s sections that still count, those first looked in
         * short of [scannedFrom] and last at or past [here], and those [probe] looked in from there.
         */
        fun of(
            journey: Journey,
            track: Track,
            car: CarOnTrack,
            lockAlong: LockAlong?,
            kept: ClearAhead?,
            here: Double,
            scannedFrom: Double,
            lookedTo: Double,
            probe: CarRoom.BlockProbe,
            time: Long,
        ): ClearAhead {
            val isOnward = journey.isOnward
            fun isShortOf(along: Double, of: Double) = if (isOnward) along < of else along > of
            val sections = HashMap<Long, CarRoom.SectionMet>()
            kept?.sectionsMet?.forEach { (section, met) ->
                val isStillAhead = !isShortOf(met.last, here)
                if (isShortOf(met.first, scannedFrom) && isStillAhead) sections[section] = met
            }
            for ((section, met) in probe.sectionsMet) {
                val earlier = sections[section]
                sections[section] = if (earlier == null) met else CarRoom.SectionMet(earlier.first, met.last)
            }
            return ClearAhead(journey, track, car, lockAlong, lookedTo, sections, time)
        }
    }
}
