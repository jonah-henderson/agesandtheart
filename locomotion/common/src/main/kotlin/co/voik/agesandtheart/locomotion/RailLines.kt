package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.CarRoom
import co.voik.agesandtheart.locomotion.ride.CarState
import co.voik.agesandtheart.locomotion.ride.Pace
import co.voik.agesandtheart.locomotion.track.Chain
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Hold
import co.voik.agesandtheart.locomotion.track.Mounting
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.BlockPos
import net.minecraft.core.UUIDUtil
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.util.datafix.DataFixTypes
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.world.level.saveddata.SavedDataType
import java.util.Optional
import java.util.UUID
import kotlin.math.abs

/**
 * A car, the anchors of the track it runs on and that track as last laid, how the car is mounted on it, the pace it is run
 * at, and the players sitting in the car, whether or not they are here.
 */
data class RailLine(
    val id: Int,
    val route: List<BlockPos>,
    val track: Track,
    val mounting: Mounting,
    val pace: Pace,
    val car: CarState = CarState(),
    val seated: List<UUID> = emptyList(),
) {
    fun poseAt(time: Double): CarPose = CarPose.of(track, mounting, car, time)

    companion object {
        val CODEC: Codec<RailLine> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.INT.fieldOf("id").forGetter(RailLine::id),
                BlockPos.CODEC.listOf().optionalFieldOf("route", emptyList()).forGetter(RailLine::route),
                Track.CODEC.fieldOf("track").forGetter(RailLine::track),
                Mounting.CODEC.optionalFieldOf("mounting").forGetter { Optional.of(it.mounting) },
                Mounting.BEFORE_GAUGES.optionalFieldOf("style").forGetter { Optional.empty() },
                Pace.CODEC.fieldOf("pace").forGetter(RailLine::pace),
                CarState.CODEC.fieldOf("car").forGetter(RailLine::car),
                UUIDUtil.CODEC.listOf().optionalFieldOf("seated", emptyList()).forGetter(RailLine::seated),
            ).apply(instance) { id, route, track, mounting, before, pace, car, seated ->
                RailLine(id, route, track, mounting.or { before }.orElse(Mounting(Gauge.ONE_RAIL, Hold.HANGING)), pace, car, seated)
            }
        }
    }
}

/**
 * Every line in a level, saved with it. A line is the whole truth of its car: a [RailCar] is only its body, stood where the
 * line says it is while that place is loaded, so a car crosses ground nobody is near and arrives on time.
 */
class RailLines private constructor(saved: List<RailLine>) : SavedData() {
    private val byId: MutableMap<Int, RailLine> = saved.associateByTo(LinkedHashMap(), RailLine::id)
    private val bodies = mutableMapOf<Int, RailCar>()

    /** Who has logged out of a car and not been seated again: everyone, as a level opens. */
    private val away: MutableSet<UUID> = saved.flatMapTo(mutableSetOf(), RailLine::seated)

    /** Raised by every change clients have to hear of. */
    var revision = 0
        private set

    val all: List<RailLine> get() = byId.values.toList()

    operator fun get(id: Int): RailLine? = byId[id]

    /** A car mounted as [mounting] put on [chain], laid as [track], standing at [anchor] and facing onward. */
    fun place(chain: Chain, track: Track, anchor: BlockPos, mounting: Mounting, pace: Pace): RailLine? {
        val standingAt = track.distanceToPoint(chain.anchors.indexOf(anchor).takeIf { it >= 0 } ?: return null)
        val line = RailLine(
            id = (byId.keys.maxOrNull() ?: 0) + 1,
            route = chain.anchors,
            track = track,
            mounting = mounting,
            pace = pace,
            car = CarState(standingAt = standingAt),
        )
        keep(line)
        return line
    }

    /** The line whose track runs through [anchor], if any. */
    fun lineThrough(anchor: BlockPos): RailLine? = byId.values.firstOrNull { anchor in it.route }

    /**
     * Moves every car to follow [network] as it now is. A car whose track is unchanged carries on; any other is stood at the
     * anchor it was nearest, on the track through it now, facing as it did; and one whose anchor is gone is taken off.
     */
    fun followTrack(network: TrackNetwork, level: ServerLevel) {
        val time = level.gameTime.toDouble()
        for (line in all) {
            val followed = followed(line, network, time)
            if (followed == null) byId.remove(line.id) else byId[line.id] = followed
        }
        changed()
    }

    private fun followed(line: RailLine, network: TrackNetwork, time: Double): RailLine? {
        val here = line.car.distanceAt(line.track, time)
        val nearest = line.route.indices.minByOrNull { abs(line.track.distanceToPoint(it) - here) }?.let(line.route::get)
            ?: return null
        val chain = network.chainThrough(nearest, line.mounting.gauge)?.orientedLike(line.route) ?: return null
        val track = network.trackOf(chain)
        val isUnchanged = chain.anchors == line.route && track.points == line.track.points
        if (isUnchanged) return line
        val standingAt = network.distanceAlong(chain, track, nearest) ?: return null
        val facing = line.track.towardAt(here).scale(if (line.car.facesOnward) 1.0 else -1.0)
        val facesOnward = track.towardAt(standingAt).dot(facing) >= 0
        return line.copy(
            route = chain.anchors,
            track = track,
            car = CarState(facesOnward = facesOnward, standingAt = standingAt),
        )
    }

    fun remove(id: Int): Boolean {
        val isGone = byId.remove(id) != null
        if (isGone) changed()
        return isGone
    }

    /**
     * Sends the car on line [id] the way it faces, to the next dock or the end of its track, as far as it has room; false
     * where it is busy, has no track that way, or something is already in its way.
     */
    fun send(id: Int, level: ServerLevel): Boolean = moveCar(id) { line ->
        asFarAsItHasRoom(line, line.car.sent(level.gameTime, line.track, line.pace, docksAlong(line, level)), level)
    }

    /** Brakes the car on line [id] to a halt where it is, as sharply as its pace stops; false where it is not moving. */
    fun stop(id: Int, level: ServerLevel): Boolean {
        val line = byId[id] ?: return false
        val stopped = line.car.stopped(level.gameTime, line.track, line.pace) ?: return false
        keep(line.copy(car = stopped))
        return true
    }

    /** How far along [line]'s track each dock on it is. */
    private fun docksAlong(line: RailLine, level: ServerLevel): List<Double> = line.route.indices
        .filter { DockBlock.exitSideOf(level.getBlockState(line.route[it])) != null }
        .map(line.track::distanceToPoint)

    /** How a call to [dock] went. */
    enum class Called(val key: String) { COMING("car_coming"), THERE_ALREADY("car_here"), BUSY("car_busy"), BLOCKED("car_blocked"), NO_CAR("no_car") }

    /** Sends the car on the track through [dock] there, as far as it has room. */
    fun callTo(dock: BlockPos, level: ServerLevel): Called {
        val line = lineThrough(dock) ?: return Called.NO_CAR
        val at = line.track.distanceToPoint(line.route.indexOf(dock))
        val time = level.gameTime
        if (!line.car.isAtRest(line.track, time.toDouble())) return Called.BUSY
        val called = line.car.calledTo(time, line.track, line.pace, at) ?: return Called.THERE_ALREADY
        val moved = asFarAsItHasRoom(line, called, level) ?: return Called.BLOCKED
        keep(line.copy(car = moved))
        return Called.COMING
    }

    /** [moved], its journey ended where the car last has room; null where it has none to set off into. */
    private fun asFarAsItHasRoom(line: RailLine, moved: CarState?, level: ServerLevel): CarState? {
        val journey = moved?.journey ?: return null
        val blocked = CarRoom.firstBlocked(line.track, line.mounting, level, journey.from, journey.to, level::isLoaded) ?: return moved
        val stopAt = blocked.lastClear?.takeIf { abs(it - journey.from) > NOT_WORTH_SETTING_OFF } ?: return null
        return moved.copy(journey = journey.copy(to = stopAt))
    }

    /** The dock the car on [line] stands at, at rest, if any. */
    fun dockStoodAt(line: RailLine, level: ServerLevel): BlockPos? {
        val time = level.gameTime.toDouble()
        if (!line.car.isAtRest(line.track, time)) return null
        val here = line.car.distanceAt(line.track, time)
        return line.route.withIndex()
            .firstOrNull { (index, _) -> abs(line.track.distanceToPoint(index) - here) < AT_A_DOCK }
            ?.value
            ?.takeIf { DockBlock.exitSideOf(level.getBlockState(it)) != null }
    }

    /**
     * Brakes the car on [line] short of a block come into its way, looking ahead as far as it takes to stop and a little
     * more; or halts it where that is too near. Null where its way ahead is clear, or it is not moving.
     */
    private fun stoppedShort(line: RailLine, level: ServerLevel): RailLine? {
        val time = level.gameTime
        val journey = line.car.journey ?: return null
        if (journey.isOverBy(line.track, time.toDouble())) return null
        val here = line.car.distanceAt(line.track, time.toDouble())
        val speed = line.car.speedAt(line.track, time.toDouble())
        val lookingAhead = speed * line.pace.stopTicks / 2 + LOOKED_PAST_STOPPING + speed * LOOKED_AHEAD_EVERY
        val lookedTo = if (journey.isOnward) minOf(here + lookingAhead, journey.to) else maxOf(here - lookingAhead, journey.to)
        val blocked = CarRoom.firstBlocked(line.track, line.mounting, level, here, lookedTo, level::isLoaded) ?: return null
        val stopAt = blocked.lastClear ?: here
        return line.copy(car = line.car.stoppedShort(time, line.track, line.pace, stopAt))
    }

    /** Turns the car on line [id] right round; false where it is busy. */
    fun turnRound(id: Int, level: ServerLevel): Boolean = moveCar(id) { it.car.turnedRound(level.gameTime, it.track) }

    fun setPace(id: Int, pace: Pace): Boolean = change(id) { it.copy(pace = pace) }

    private fun change(id: Int, changed: (RailLine) -> RailLine): Boolean {
        val line = byId[id] ?: return false
        keep(changed(line))
        return true
    }

    private fun moveCar(id: Int, move: (RailLine) -> CarState?): Boolean {
        val line = byId[id] ?: return false
        val moved = move(line) ?: return false
        keep(line.copy(car = moved))
        return true
    }

    private fun keep(line: RailLine) {
        byId[line.id] = line
        changed()
    }

    private fun changed() {
        revision++
        setDirty()
    }

    /** Moves each car's body to where its line says it is, standing one wherever that has just been loaded. */
    fun tick(level: ServerLevel) {
        bodies.values.removeIf { it.isRemoved }
        val isTimeToLookAhead = level.gameTime % LOOKED_AHEAD_EVERY == 0L
        for (seen in all) {
            val stopped = if (isTimeToLookAhead) stoppedShort(seen, level) else null
            if (stopped != null) keep(stopped)
            val line = stopped ?: seen
            val pose = line.poseAt(level.gameTime.toDouble())
            val body = bodies[line.id] ?: standBody(line, pose, level)
            if (body != null) moveBody(body, pose, level)
            noteSeated(line, bodies[line.id], pose, level)
        }
        bodies.filterKeys { it !in byId }.values.forEach(RailCar::discard)
    }

    private fun standBody(line: RailLine, pose: CarPose, level: ServerLevel): RailCar? {
        if (!isLoadedAt(pose, level)) return null
        val body = LocomotionContent.RAIL_CAR.create(level, EntitySpawnReason.LOAD) ?: return null
        body.lineId = line.id
        body.hang(pose)
        if (!level.addFreshEntity(body)) return null
        bodies[line.id] = body
        return body
    }

    /** A car with a player in it goes on over ground still being loaded; an empty one leaves its body behind. */
    private fun moveBody(body: RailCar, pose: CarPose, level: ServerLevel) {
        val carriesAPlayer = body.passengers.any { it is ServerPlayer }
        if (!carriesAPlayer && !isLoadedAt(pose, level)) {
            bodies.remove(body.lineId)
            body.discard()
            return
        }
        body.hang(pose)
        body.passengers.forEach(body::positionRider)
    }

    private fun isLoadedAt(pose: CarPose, level: ServerLevel) = level.isPositionEntityTicking(BlockPos.containing(pose.heldAt))

    /**
     * Remembers who sits in [line]'s car. Whoever logs out of it still does, and is seated again where it has got to by
     * the time they are back.
     */
    private fun noteSeated(line: RailLine, body: RailCar?, pose: CarPose, level: ServerLevel) {
        val riding = body?.passengers.orEmpty().filterIsInstance<ServerPlayer>().map { it.uuid }
        val stillSeated = line.seated.filter { it !in riding && isStillSeated(it, body, pose, level) }
        away.removeAll(riding.toSet())
        away.addAll(stillSeated)
        val seated = riding + stillSeated
        if (seated == line.seated) return
        byId[line.id] = line.copy(seated = seated)
        setDirty()
    }

    /** Whether [seated], who is not riding, has only logged out, or is back and not yet in [body]. */
    private fun isStillSeated(seated: UUID, body: RailCar?, pose: CarPose, level: ServerLevel): Boolean {
        val player = level.server.playerList.getPlayer(seated) ?: return true
        val hasGotOut = seated !in away || player.level() !== level || !player.isAlive
        if (hasGotOut) return false
        if (body != null) return !player.startRiding(body, true, false)
        val seat = pose.place(RailCar.SEATS.first())
        player.teleportTo(seat.x, seat.y, seat.z)
        player.resetFallDistance()
        return true
    }

    companion object {
        /** How near a dock a car at rest must stand to be at it, in blocks. */
        private const val AT_A_DOCK = 0.5

        /** A run shorter than this, in blocks, is not begun. */
        private const val NOT_WORTH_SETTING_OFF = 0.25

        /** How often a moving car looks ahead for a block in its way, in ticks, and how far past its stopping it looks, in blocks. */
        private const val LOOKED_AHEAD_EVERY = 2L
        private const val LOOKED_PAST_STOPPING = 2.0

        private val CODEC: Codec<RailLines> =
            RailLine.CODEC.listOf().fieldOf("lines").codec().xmap(::RailLines, RailLines::all)

        private val TYPE: SavedDataType<RailLines> =
            SavedDataType(Locomotion.id("lines"), { RailLines(emptyList()) }, CODEC, DataFixTypes.LEVEL)

        fun of(level: ServerLevel): RailLines = level.dataStorage.computeIfAbsent(TYPE)
    }
}
