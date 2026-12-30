package co.voik.agesandtheart.age.consequence

import co.voik.agesandtheart.age.AgeComposition
import co.voik.agesandtheart.age.aspect.Aspect
import co.voik.agesandtheart.age.aspect.Phenomena
import co.voik.agesandtheart.location
import co.voik.agesandtheart.platform.Services
import io.netty.buffer.ByteBuf
import net.minecraft.core.registries.Registries
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import java.util.concurrent.ConcurrentHashMap

/**
 * Which Ages a compass finds nothing to point at in, a lodestone's too: those written `electromagnetic`
 * ([Phenomena.COMPASSES_SPIN]). The client turns the needle (`CompassAngleStateMixin`), so the server tells it which.
 */
object SpinningCompasses {

    private val onClient: MutableSet<ResourceKey<Level>> = ConcurrentHashMap.newKeySet()

    /** Tells the clients in [level] whether compasses spin there, on a slow beat. */
    fun keep(level: ServerLevel, composition: AgeComposition) {
        if (level.server.tickCount % TELLING_THE_CLIENT != 0 || level.players().isEmpty()) return
        val spin = composition.optionsFor(Aspect.PHENOMENA, 0).isTrue(Phenomena.COMPASSES_SPIN)
        val telling = SpinningCompassesPayload(level.dimension().identifier(), spin)
        for (player in level.players()) Services.NETWORK.sendToPlayer(player, telling)
    }

    fun remember(payload: SpinningCompassesPayload) {
        val age = ResourceKey.create(Registries.DIMENSION, payload.age)
        if (payload.spin) onClient += age else onClient -= age
    }

    /** Whether a compass seen in [level] finds nothing to point at. */
    @JvmStatic
    fun spinIn(level: Level): Boolean = level.dimension() in onClient

    fun disconnected() = onClient.clear()

    private const val TELLING_THE_CLIENT = 20
}

/** Whether compasses spin in the Age named [age]. */
data class SpinningCompassesPayload(val age: Identifier, val spin: Boolean) : CustomPacketPayload {

    override fun type(): CustomPacketPayload.Type<SpinningCompassesPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<SpinningCompassesPayload> = CustomPacketPayload.Type("spinning_compasses".location())

        val STREAM_CODEC: StreamCodec<ByteBuf, SpinningCompassesPayload> = StreamCodec.composite(
            Identifier.STREAM_CODEC,
            SpinningCompassesPayload::age,
            ByteBufCodecs.BOOL,
            SpinningCompassesPayload::spin,
            ::SpinningCompassesPayload,
        )
    }
}
