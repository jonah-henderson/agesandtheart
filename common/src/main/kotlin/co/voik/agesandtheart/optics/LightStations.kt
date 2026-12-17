package co.voik.agesandtheart.optics

import co.voik.agesandtheart.content.LightRiding
import co.voik.agesandtheart.location
import co.voik.agesandtheart.platform.Services
import io.netty.buffer.ByteBuf
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.util.StringUtil
import net.minecraft.world.phys.Vec3

/** What a station's screen shows and what is asked through it, every answer worked out again here. */
object LightStations {
    const val LONGEST_NAME = 50

    /** Opens the screen of the station whose lower half is at [station], on every other named one on its network. */
    fun openFor(player: ServerPlayer, level: ServerLevel, station: BlockPos) {
        val here = level.getBlockEntity(station) as? LightStationBlockEntity ?: return
        Services.NETWORK.sendToPlayer(player, LightStationPayload(station, here.name, listedFrom(level, station)))
    }

    /** Every other named station on the network of the one at [station], by name. */
    fun listedFrom(level: ServerLevel, station: BlockPos): List<ListedStation> {
        val lit = LightRoutes.stationsReachedFrom(level, station)
        val joined = LightRoutes.stationsJoinedTo(level, station) + lit
        return NamedStations.of(level).standing(level).filterKeys { it in joined }
            .map { (at, name) -> ListedStation(at, name, at in lit) }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, ListedStation::name).thenBy { it.at })
    }

    fun rename(player: ServerPlayer, payload: LightStationNamePayload) {
        val station = inReach(player, payload.station) ?: return
        val name = StringUtil.filterText(payload.name).trim().take(LONGEST_NAME)
        if (name != station.name) station.rename(player.level(), name)
    }

    /** Carries [player] to the station they chose, if light still leads there. */
    fun ride(player: ServerPlayer, payload: LightStationRidePayload) {
        val station = inReach(player, payload.station)?.blockPos ?: return
        val mayRide = player.isAlive && !player.isSpectator && LightRiding.wornBy(player) && !LightPulse.isLight(player)
        if (!mayRide || payload.to == station || payload.to !in NamedStations.of(player.level()).standing(player.level())) return
        val route = LightRoutes.between(player.level(), station, payload.to)
        if (route == null) player.sendOverlayMessage(Component.translatable(WENT_DARK)) else LightPulse.send(player.level(), player, station, payload.to, route)
    }

    private fun inReach(player: ServerPlayer, station: BlockPos): LightStationBlockEntity? {
        val isNear = player.level().isLoaded(station) && player.position().closerThan(Vec3.atCenterOf(station), USED_WITHIN)
        return if (isNear) player.level().getBlockEntity(station) as? LightStationBlockEntity else null
    }

    private const val WENT_DARK = "block.agesandtheart.astrite_terminal.went_dark"

    /** How near its user has to be to what their screen is of, in blocks. */
    private const val USED_WITHIN = 8.0
}

/** A station as another's screen lists it, and whether lit light leads to it from there. */
data class ListedStation(val at: BlockPos, val name: String, val isLit: Boolean) {
    companion object {
        val STREAM_CODEC: StreamCodec<ByteBuf, ListedStation> = StreamCodec.composite(
            BlockPos.STREAM_CODEC, ListedStation::at,
            ByteBufCodecs.STRING_UTF8, ListedStation::name,
            ByteBufCodecs.BOOL, ListedStation::isLit,
            ::ListedStation,
        )
    }
}

/** The station at [station], called [name], and the [others] on its network, sent to whoever used it, whose screen opens. */
data class LightStationPayload(val station: BlockPos, val name: String, val others: List<ListedStation>) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<LightStationPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<LightStationPayload> = CustomPacketPayload.Type("astrite_terminal".location())
        val STREAM_CODEC: StreamCodec<ByteBuf, LightStationPayload> = StreamCodec.composite(
            BlockPos.STREAM_CODEC, LightStationPayload::station,
            ByteBufCodecs.STRING_UTF8, LightStationPayload::name,
            ListedStation.STREAM_CODEC.apply(ByteBufCodecs.list()), LightStationPayload::others,
            ::LightStationPayload,
        )
    }
}

/** What the station at [station] is to be called from now on. */
data class LightStationNamePayload(val station: BlockPos, val name: String) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<LightStationNamePayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<LightStationNamePayload> = CustomPacketPayload.Type("astrite_terminal_name".location())
        val STREAM_CODEC: StreamCodec<ByteBuf, LightStationNamePayload> = StreamCodec.composite(
            BlockPos.STREAM_CODEC, LightStationNamePayload::station,
            ByteBufCodecs.stringUtf8(LightStations.LONGEST_NAME), LightStationNamePayload::name,
            ::LightStationNamePayload,
        )
    }
}

/** A player's choice, at the station at [station], to be carried to the one at [to]. */
data class LightStationRidePayload(val station: BlockPos, val to: BlockPos) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<LightStationRidePayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<LightStationRidePayload> = CustomPacketPayload.Type("astrite_terminal_ride".location())
        val STREAM_CODEC: StreamCodec<ByteBuf, LightStationRidePayload> = StreamCodec.composite(
            BlockPos.STREAM_CODEC, LightStationRidePayload::station,
            BlockPos.STREAM_CODEC, LightStationRidePayload::to,
            ::LightStationRidePayload,
        )
    }
}
