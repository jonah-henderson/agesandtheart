package co.voik.agesandtheart.age.phenomena

import co.voik.agesandtheart.location
import co.voik.agesandtheart.platform.Services
import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import java.util.concurrent.ConcurrentHashMap

/**
 * Every storm still in a level's sky, told to everyone in that level once a second, so its lights go on after the
 * storm itself is past a client's view distance — out on the sea in a boat, say — and vanilla stops tracking it.
 *
 * **Kept apart from the entities**, which pause and unload with their chunks: a storm is on this list from when it
 * gathers until its last body would have fallen, whether or not anything is ticking it. Not saved; a storm puts itself
 * back on it when it next ticks.
 */
object StormSightings {

    private val inTheSky = ConcurrentHashMap<ResourceKey<Level>, MutableMap<Long, StormCourse>>()

    /** [course] is in [level]'s sky. */
    fun sighted(level: ServerLevel, course: StormCourse) {
        inTheSky.computeIfAbsent(level.dimension()) { ConcurrentHashMap() }[course.identity] = course
    }

    /** Drops what has fallen, and tells each level's players what is left, on a slow beat. */
    fun tick(server: MinecraftServer) {
        if (server.tickCount % TELLING_THE_CLIENT != 0) return
        for ((dimension, courses) in inTheSky) {
            val level = server.getLevel(dimension)
            if (level == null) {
                inTheSky.remove(dimension)
                continue
            }
            courses.values.removeIf { it.lastFallsAt < level.gameTime }
            if (courses.isEmpty()) continue
            val telling = StormSightingsPayload(dimension.identifier(), courses.values.toList())
            for (player in level.players()) Services.NETWORK.sendToPlayer(player, telling)
        }
    }

    fun serverStopped() = inTheSky.clear()

    /** How often a client is told what is in its sky, in ticks. */
    private const val TELLING_THE_CLIENT = 20
}

/** The storms in the sky of the level named [age], for a client to draw. */
data class StormSightingsPayload(val age: Identifier, val courses: List<StormCourse>) : CustomPacketPayload {

    override fun type(): CustomPacketPayload.Type<StormSightingsPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<StormSightingsPayload> = CustomPacketPayload.Type("storm_sightings".location())

        val STREAM_CODEC: StreamCodec<ByteBuf, StormSightingsPayload> = StreamCodec.composite(
            Identifier.STREAM_CODEC,
            StormSightingsPayload::age,
            StormCourse.STREAM_CODEC.apply(ByteBufCodecs.list()),
            StormSightingsPayload::courses,
            ::StormSightingsPayload,
        )
    }
}
