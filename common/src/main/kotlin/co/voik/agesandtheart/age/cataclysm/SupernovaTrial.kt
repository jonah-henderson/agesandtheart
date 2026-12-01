package co.voik.agesandtheart.age.cataclysm

import co.voik.agesandtheart.location
import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.Identifier
import net.minecraft.util.StringRepresentable

/**
 * The candidates for how the front lighting the magnetosphere of the Age itself reads from the ground, as the outline
 * round every other body does for theirs (design §5.3 "The supernova"): the sheath seen from inside, its edge a bright
 * line circling the sky with its nose at the sun's bearing; the bow shock, a bright ring standing off round the sun;
 * and the aurora driven down from the poles until it fills the sky. All draws the three together, the sheath and the
 * aurora filling the sky and the bow shock making it read as something physical; none leaves the other bodies'
 * outlines alone.
 */
enum class MagnetosphereGlow(private val serializedName: String) : StringRepresentable {
    NONE("none"),
    SHEATH("sheath"),
    BOW_SHOCK("bow_shock"),
    AURORA("aurora"),
    ALL("all"),
    ;

    override fun getSerializedName(): String = serializedName

    companion object {
        val STREAM_CODEC: StreamCodec<ByteBuf, MagnetosphereGlow> =
            ByteBufCodecs.idMapper({ entries[it] }, MagnetosphereGlow::ordinal)
    }
}

/**
 * A supernova's sky drawn by hand to try its looks, ending nothing: [secondsAtSet] seconds after the explosion when
 * it was set, at [setAtGameTime], running on at [pace] times real time (nought holds it there), the Age's own
 * magnetosphere lighting as [glow]. Never saved.
 */
data class SupernovaTrial(val secondsAtSet: Float, val setAtGameTime: Long, val pace: Float, val glow: MagnetosphereGlow) {

    /** How many seconds after the explosion it is at [gameTime], fractional ticks and all. */
    fun secondsAt(gameTime: Double): Float = secondsAtSet + ((gameTime - setAtGameTime) / TICKS_PER_SECOND * pace).toFloat()

    companion object {
        private const val TICKS_PER_SECOND = 20.0

        val STREAM_CODEC: StreamCodec<ByteBuf, SupernovaTrial> = StreamCodec.composite(
            ByteBufCodecs.FLOAT,
            SupernovaTrial::secondsAtSet,
            ByteBufCodecs.VAR_LONG,
            SupernovaTrial::setAtGameTime,
            ByteBufCodecs.FLOAT,
            SupernovaTrial::pace,
            MagnetosphereGlow.STREAM_CODEC,
            SupernovaTrial::glow,
            ::SupernovaTrial,
        )
    }
}

/** The supernova trial in the level named [level], or none where [isShown] is false, for a client to draw. */
data class SupernovaTrialPayload(val level: Identifier, val trial: SupernovaTrial, val isShown: Boolean) : CustomPacketPayload {

    override fun type(): CustomPacketPayload.Type<SupernovaTrialPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<SupernovaTrialPayload> = CustomPacketPayload.Type("supernova_trial".location())

        val STREAM_CODEC: StreamCodec<ByteBuf, SupernovaTrialPayload> = StreamCodec.composite(
            Identifier.STREAM_CODEC,
            SupernovaTrialPayload::level,
            SupernovaTrial.STREAM_CODEC,
            SupernovaTrialPayload::trial,
            ByteBufCodecs.BOOL,
            SupernovaTrialPayload::isShown,
            ::SupernovaTrialPayload,
        )
    }
}
