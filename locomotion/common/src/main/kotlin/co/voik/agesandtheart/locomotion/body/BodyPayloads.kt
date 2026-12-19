package co.voik.agesandtheart.locomotion.body

import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.platform.Services
import io.netty.buffer.ByteBuf
import net.minecraft.core.registries.Registries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.NbtAccounter
import net.minecraft.nbt.NbtIo
import net.minecraft.nbt.NbtOps
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.Level
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** A client asking for the body numbered [id] in the level it is in, which it has not been sent. */
data class WantCarBodyPayload(val id: Int) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<WantCarBodyPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<WantCarBodyPayload> = CustomPacketPayload.Type(Locomotion.id("want_car_body"))
        val STREAM_CODEC: StreamCodec<ByteBuf, WantCarBodyPayload> =
            ByteBufCodecs.VAR_INT.map(::WantCarBodyPayload, WantCarBodyPayload::id)

        /** Sends it in pieces, so that no body is too large to send. */
        fun handle(player: ServerPlayer, payload: WantCarBodyPayload) {
            val level = player.level()
            val body = CarBodies.of(level)[payload.id] ?: return
            val pieces = BodyBytes.of(body).asList().chunked(PIECE_SIZE)
            pieces.forEachIndexed { index, piece ->
                val sent = CarBodyPiecePayload(level.dimension(), payload.id, index, pieces.size, piece.toByteArray())
                Services.NETWORK.sendToPlayer(player, sent)
            }
        }

        /** Well under the most a payload may carry. */
        private const val PIECE_SIZE = 256 * 1024
    }
}

/** Piece [index] of [pieces] of the body numbered [id] in [dimension], as [BodyBytes] writes it. */
class CarBodyPiecePayload(val dimension: ResourceKey<Level>, val id: Int, val index: Int, val pieces: Int, val bytes: ByteArray) :
    CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<CarBodyPiecePayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<CarBodyPiecePayload> = CustomPacketPayload.Type(Locomotion.id("car_body_piece"))
        val STREAM_CODEC: StreamCodec<ByteBuf, CarBodyPiecePayload> = StreamCodec.composite(
            ResourceKey.streamCodec(Registries.DIMENSION), CarBodyPiecePayload::dimension,
            ByteBufCodecs.VAR_INT, CarBodyPiecePayload::id,
            ByteBufCodecs.VAR_INT, CarBodyPiecePayload::index,
            ByteBufCodecs.VAR_INT, CarBodyPiecePayload::pieces,
            ByteBufCodecs.BYTE_ARRAY, CarBodyPiecePayload::bytes,
            ::CarBodyPiecePayload,
        )
    }
}

/** A body as the bytes it is sent as: its saved form, compressed. */
object BodyBytes {
    private const val BODY = "body"

    fun of(body: CarBody): ByteArray {
        val tag = CarBody.CODEC.encodeStart(NbtOps.INSTANCE, body).getOrThrow()
        val out = ByteArrayOutputStream()
        NbtIo.writeCompressed(CompoundTag().apply { put(BODY, tag) }, out)
        return out.toByteArray()
    }

    fun bodyFrom(bytes: ByteArray): CarBody? {
        val read = runCatching { NbtIo.readCompressed(ByteArrayInputStream(bytes), NbtAccounter.unlimitedHeap()) }.getOrNull() ?: return null
        val tag = read.get(BODY) ?: return null
        return CarBody.CODEC.parse(NbtOps.INSTANCE, tag).result().orElse(null)
    }
}
