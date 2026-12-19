package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.CarState
import co.voik.agesandtheart.locomotion.ride.Pace
import co.voik.agesandtheart.locomotion.track.Chain
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import co.voik.agesandtheart.locomotion.track.TrackStyle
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
import java.util.UUID
import kotlin.math.abs

/**
 * A car, the anchors of the track it runs on and that track as last laid, what it is built as, the pace it is run at, and
 * the players sitting in the car, whether or not they are here.
 */
data class RailLine(
    val id: Int,
    val route: List<BlockPos>,
    val track: Track,
    val style: TrackStyle,
    val pace: Pace,
    val car: CarState = CarState(),
    val seated: List<UUID> = emptyList(),
) {
    fun poseAt(time: Double): CarPose = CarPose.of(track, style, car, time)

    companion object {
        val CODEC: Codec<RailLine> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.INT.fieldOf("id").forGetter(RailLine::id),
                BlockPos.CODEC.listOf().optionalFieldOf("route", emptyList()).forGetter(RailLine::route),
                Track.CODEC.fieldOf("track").forGetter(RailLine::track),
                TrackStyle.CODEC.optionalFieldOf("style", TrackStyle.ONE_RAIL_HANGING).forGetter(RailLine::style),
                Pace.CODEC.fieldOf("pace").forGetter(RailLine::pace),
                CarState.CODEC.fieldOf("car").forGetter(RailLine::car),
                UUIDUtil.CODEC.listOf().optionalFieldOf("seated", emptyList()).forGetter(RailLine::seated),
            ).apply(instance, ::RailLine)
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

    /** A car put on [chain], laid as [track], standing at [anchor] and facing onward. */
    fun place(chain: Chain, track: Track, anchor: BlockPos, pace: Pace): RailLine? {
        val standingAt = track.distanceToPoint(chain.anchors.indexOf(anchor).takeIf { it >= 0 } ?: return null)
        val line = RailLine(
            id = (byId.keys.maxOrNull() ?: 0) + 1,
            route = chain.anchors,
            track = track,
            style = chain.style,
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
        val chain = network.chainThrough(nearest)?.orientedLike(line.route) ?: return null
        val track = network.trackOf(chain)
        val isUnchanged = chain.anchors == line.route && track.points == line.track.points
        if (isUnchanged) return line
        val standingAt = network.distanceAlong(chain, track, nearest) ?: return null
        val facing = line.track.towardAt(here).scale(if (line.car.facesOnward) 1.0 else -1.0)
        val facesOnward = track.towardAt(standingAt).dot(facing) >= 0
        return line.copy(
            route = chain.anchors,
            track = track,
            style = chain.style,
            car = CarState(facesOnward = facesOnward, standingAt = standingAt),
        )
    }

    fun remove(id: Int): Boolean {
        val isGone = byId.remove(id) != null
        if (isGone) changed()
        return isGone
    }

    /** Sends the car on line [id] the way it faces; false where it is busy or has no track that way. */
    fun send(id: Int, level: ServerLevel): Boolean = moveCar(id) { it.car.sent(level.gameTime, it.track, it.pace) }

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
        for (line in all) {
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
        body.heedKeys(this, level)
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
        private val CODEC: Codec<RailLines> =
            RailLine.CODEC.listOf().fieldOf("lines").codec().xmap(::RailLines, RailLines::all)

        private val TYPE: SavedDataType<RailLines> =
            SavedDataType(Locomotion.id("lines"), { RailLines(emptyList()) }, CODEC, DataFixTypes.LEVEL)

        fun of(level: ServerLevel): RailLines = level.dataStorage.computeIfAbsent(TYPE)
    }
}
