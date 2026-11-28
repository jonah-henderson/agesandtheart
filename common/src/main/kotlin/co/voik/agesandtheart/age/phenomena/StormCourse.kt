package co.voik.agesandtheart.age.phenomena

import io.netty.buffer.ByteBuf
import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.world.level.Level
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.phys.Vec3

/**
 * Everything a storm's sky is drawn from and its bodies are thrown along, and nothing else: where it stands, when it
 * gathered, and the numbers its flights are worked out from.
 *
 * **What the sky and the ground both ask**, so a light and the rock it hands over to cannot disagree. A [MeteorStorm]
 * answers with its own; a client far from a storm is sent this instead ([StormSightings]), so its lights go on in the
 * sky after the storm itself is out of its reach.
 */
data class StormCourse(
    /** The storm's own identity, which every body's flight is mixed from. */
    val identity: Long,
    val x: Double,
    val y: Double,
    val z: Double,
    val gatheredAt: Long,
    val bodies: Int,
    val falling: Int,
    val slant: Float,
    val reach: Float,
    val pace: Float,
    val colour: String?,
    val cyclePeriod: Int?,
    val size: Float,
    val isStray: Boolean,
    /** The bearing its bodies come in on: its own, off its identity, unless something named one. */
    val bearing: Float = MeteorFlight.bearingOf(identity).toFloat(),
    /** Its lights' way off its Age's rings, or null for a storm that did not come of them. */
    val ringPath: RingPath? = null,
) {

    /** How far through its life this is at [gameTime], in ticks. */
    fun ageAt(gameTime: Long): Int {
        if (gatheredAt == MeteorStorm.NEVER) return JUST_GATHERED
        return (gameTime - gatheredAt).toInt().coerceAtLeast(JUST_GATHERED)
    }

    /** When its last body has fallen, on the world's clock: after this nothing of it is left in the sky. */
    val lastFallsAt: Long get() = gatheredAt + MeteorStorm.APPROACHING + falling + LAST_BODY_WANDERS

    /** Every body's flight, worked out once: a pure function of the numbers above. */
    private val flights: List<MeteorFlight> by lazy {
        List(bodies) {
            MeteorFlight.of(
                identity, it, bodies, falling, MeteorStorm.APPROACHING, slant.toDouble(), reach.toDouble(), bearing.toDouble(),
            )
        }
    }

    fun flightOf(number: Int): MeteorFlight = flights[number]

    /**
     * Where a body's light hangs, [nearness] of the way from first sighting to its own fall: **a real place on the
     * body's own entry line**, closing from [MeteorStorm.TELEGRAPHED_FROM] to the range it is thrown from, at a pace
     * that keeps the telegraph as long whatever the storm's pace. A light its rings shed starts on them instead, and
     * spirals in onto that line over the whole approach ([RingShedding.offTheRings]).
     */
    fun seenFrom(level: Level, flight: MeteorFlight, nearness: Float): Vec3 {
        val stillToCome = (ALL_OF_IT - nearness).toDouble()
        val range = MeteorStorm.ENTRY_RANGE + (MeteorStorm.TELEGRAPHED_FROM - MeteorStorm.ENTRY_RANGE) * pace * stillToCome
        return landingOf(level, flight).add(lineOf(flight, nearness).scale(range))
    }

    /** Which way from where it lands a body's light lies, [nearness] of the way from first sighting to its fall. */
    private fun lineOf(flight: MeteorFlight, nearness: Float): Vec3 {
        val path = ringPath ?: return flight.entryLine
        return RingShedding.offTheRings(path.from.unit(), path.leaves.unit(), flight.entryLine, nearness)
    }

    /**
     * **Where a body is actually going, ground and all** — the one point the sky's line and the rock's flight both
     * converge on, its height asked of the world on both sides.
     */
    fun landingOf(level: Level, flight: MeteorFlight): Vec3 {
        val landsAt = BlockPos.containing(x + flight.landsAwayX, y, z + flight.landsAwayZ)
        return Vec3(landsAt.x + HALF, groundUnder(level, landsAt), landsAt.z + HALF)
    }

    /**
     * The ground a body is aimed at, or **the storm's own plane where that chunk is not loaded**: a heightmap answers
     * the bottom of the world for a chunk it does not have, on either side, which aimed the far side of a shower at
     * bedrock. The storm's own height is what both sides have.
     */
    private fun groundUnder(level: Level, landsAt: BlockPos): Double {
        val loaded = level.hasChunk(SectionPos.blockToSectionCoord(landsAt.x), SectionPos.blockToSectionCoord(landsAt.z))
        if (!loaded) return y
        return level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, landsAt).y.toDouble()
    }

    companion object {
        private const val JUST_GATHERED = 0
        private const val ALL_OF_IT = 1.0f
        private const val HALF = 0.5

        /** How late past its even share the last body may fall: a flight's own wander. */
        private const val LAST_BODY_WANDERS = 14

        private fun readDirection(buffer: ByteBuf) = SkyDirection(buffer.readFloat(), buffer.readFloat())

        val STREAM_CODEC: StreamCodec<ByteBuf, StormCourse> = StreamCodec.of(
            { buffer, course ->
                buffer.writeLong(course.identity)
                buffer.writeDouble(course.x)
                buffer.writeDouble(course.y)
                buffer.writeDouble(course.z)
                buffer.writeLong(course.gatheredAt)
                ByteBufCodecs.VAR_INT.encode(buffer, course.bodies)
                ByteBufCodecs.VAR_INT.encode(buffer, course.falling)
                buffer.writeFloat(course.slant)
                buffer.writeFloat(course.reach)
                buffer.writeFloat(course.pace)
                ByteBufCodecs.STRING_UTF8.encode(buffer, course.colour ?: MeteorStorm.OWN_COLOUR)
                ByteBufCodecs.VAR_INT.encode(buffer, course.cyclePeriod ?: MeteorStorm.HOLDS_STILL)
                buffer.writeFloat(course.size)
                buffer.writeBoolean(course.isStray)
                buffer.writeFloat(course.bearing)
                buffer.writeBoolean(course.ringPath != null)
                course.ringPath?.let { path ->
                    for (direction in listOf(path.from, path.leaves)) {
                        buffer.writeFloat(direction.bearing)
                        buffer.writeFloat(direction.altitude)
                    }
                }
            },
            { buffer ->
                StormCourse(
                    identity = buffer.readLong(),
                    x = buffer.readDouble(),
                    y = buffer.readDouble(),
                    z = buffer.readDouble(),
                    gatheredAt = buffer.readLong(),
                    bodies = ByteBufCodecs.VAR_INT.decode(buffer),
                    falling = ByteBufCodecs.VAR_INT.decode(buffer),
                    slant = buffer.readFloat(),
                    reach = buffer.readFloat(),
                    pace = buffer.readFloat(),
                    colour = ByteBufCodecs.STRING_UTF8.decode(buffer).ifEmpty { null },
                    cyclePeriod = ByteBufCodecs.VAR_INT.decode(buffer).takeIf { it > MeteorStorm.HOLDS_STILL },
                    size = buffer.readFloat(),
                    isStray = buffer.readBoolean(),
                    bearing = buffer.readFloat(),
                    ringPath = if (buffer.readBoolean()) RingPath(readDirection(buffer), readDirection(buffer)) else null,
                )
            },
        )
    }
}
