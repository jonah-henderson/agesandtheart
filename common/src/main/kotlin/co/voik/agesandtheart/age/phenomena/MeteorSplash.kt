package co.voik.agesandtheart.age.phenomena

import co.voik.agesandtheart.content.AgeContent
import co.voik.agesandtheart.location
import co.voik.agesandtheart.platform.Services
import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundSource

/**
 * A meteor coming down in water: a great splash heard far off, and spray thrown high, drawn by each client near
 * enough to see it (`client/MeteorSplashes`).
 */
object MeteorSplash {

    /** The splash where a body met the water's surface at [surfaceY]. */
    fun make(level: ServerLevel, x: Double, surfaceY: Double, z: Double) {
        val pitch = LOWEST_PITCH + level.random.nextFloat() * PITCH_SPREAD
        level.playSound(null, x, surfaceY, z, AgeContent.METEOR_SPLASH, SoundSource.BLOCKS, HEARD_AS_FAR_AS / A_SOUNDS_REACH, pitch)
        val splash = MeteorSplashPayload(x, surfaceY, z)
        for (player in level.players()) {
            if (player.distanceToSqr(x, surfaceY, z) < SEEN_FROM * SEEN_FROM) Services.NETWORK.sendToPlayer(player, splash)
        }
    }

    /** How far off the splash is heard, against the sixteen blocks a sound at full volume reaches. */
    private const val HEARD_AS_FAR_AS = 96.0f
    private const val A_SOUNDS_REACH = 16.0f
    private const val LOWEST_PITCH = 0.8f
    private const val PITCH_SPREAD = 0.3f

    /** How far off the spray is sent to be drawn. */
    private const val SEEN_FROM = 128.0
}

/** A meteor's splash at the water's surface, for a client to throw spray from. */
data class MeteorSplashPayload(val x: Double, val y: Double, val z: Double) : CustomPacketPayload {

    override fun type(): CustomPacketPayload.Type<MeteorSplashPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<MeteorSplashPayload> = CustomPacketPayload.Type("meteor_splash".location())

        val STREAM_CODEC: StreamCodec<ByteBuf, MeteorSplashPayload> = StreamCodec.composite(
            ByteBufCodecs.DOUBLE,
            MeteorSplashPayload::x,
            ByteBufCodecs.DOUBLE,
            MeteorSplashPayload::y,
            ByteBufCodecs.DOUBLE,
            MeteorSplashPayload::z,
            ::MeteorSplashPayload,
        )
    }
}
