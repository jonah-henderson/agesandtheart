package co.voik.agesandtheart.locomotion.ride

/**
 * Where a client has a car this tick, and where it had it a tick ago. Each is worked out once and kept: a car's line may
 * change at any moment, and what stands in the car was put where the car was then, so it is carried on from there.
 */
class PoseByTick {
    private var tick: Long? = null

    var now: CarPose? = null
        private set
    var before: CarPose? = null
        private set

    /** Brings it to [clock]'s tick, for a car [poseAt] says the pose of; where it was not kept up a tick ago, both are asked for. */
    fun bringTo(clock: RideClock, poseAt: (Double) -> CarPose) {
        if (tick == clock.ticks) return
        val wasKeptATickAgo = tick == clock.ticks - 1
        before = now?.takeIf { wasKeptATickAgo } ?: poseAt(clock.before)
        now = poseAt(clock.time)
        tick = clock.ticks
    }
}
