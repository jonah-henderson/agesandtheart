package co.voik.agesandtheart.locomotion.cargo

import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.RailLine
import co.voik.agesandtheart.locomotion.RailLines
import co.voik.agesandtheart.locomotion.body.StandingCar
import co.voik.agesandtheart.locomotion.body.StandingCars
import co.voik.agesandtheart.platform.Services
import io.netty.buffer.ByteBuf
import net.minecraft.core.BlockPos
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer

/** Which standing car a cargo port is part of, and the stations on its track it may be told to work at. */
object CargoStations {
    /** The car standing as blocks at [position], with its line, if a car's blocks hold it. */
    fun carHolding(position: BlockPos, level: ServerLevel): Pair<StandingCar, RailLine>? {
        val lines = RailLines.of(level)
        for (standing in StandingCars.of(level).all) {
            val line = lines[standing.lineId] ?: continue
            val cells = lines.bodyOf(line, level).blocks.keys
            if (standing.squared.cellOf(position) in cells) return standing to line
        }
        return null
    }

    /** Tells [player], who has just opened [port], the stations it may work at, where it is part of a car. */
    fun offer(player: ServerPlayer, port: CargoPortBlockEntity, level: ServerLevel) {
        val menu = player.containerMenu as? CargoPortMenu ?: return
        val (_, line) = carHolding(port.blockPos, level) ?: return
        val stops = RailLines.of(level).stopsOn(line, level)
        val payload = CargoStationsPayload(
            menu.containerId,
            stops.map { it.dock },
            stops.map { it.name.orEmpty() },
            stops.map { port.worksAt(it.dock) },
        )
        Services.NETWORK.sendToPlayer(player, payload)
    }
}

/** The stations a car's cargo port opened as menu [containerId] may work at, by dock, name (blank for none) and whether it does. */
data class CargoStationsPayload(
    val containerId: Int,
    val docks: List<BlockPos>,
    val names: List<String>,
    val works: List<Boolean>,
) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<CargoStationsPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<CargoStationsPayload> = CustomPacketPayload.Type(Locomotion.id("cargo_stations"))
        val STREAM_CODEC: StreamCodec<ByteBuf, CargoStationsPayload> = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, CargoStationsPayload::containerId,
            BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list()), CargoStationsPayload::docks,
            ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), CargoStationsPayload::names,
            ByteBufCodecs.BOOL.apply(ByteBufCodecs.list()), CargoStationsPayload::works,
            ::CargoStationsPayload,
        )
    }
}

/** Whether the car's cargo port open as menu [containerId] works at the station [dock]. */
data class SetCargoStationPayload(val containerId: Int, val dock: BlockPos, val works: Boolean) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<SetCargoStationPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<SetCargoStationPayload> = CustomPacketPayload.Type(Locomotion.id("set_cargo_station"))
        val STREAM_CODEC: StreamCodec<ByteBuf, SetCargoStationPayload> = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, SetCargoStationPayload::containerId,
            BlockPos.STREAM_CODEC, SetCargoStationPayload::dock,
            ByteBufCodecs.BOOL, SetCargoStationPayload::works,
            ::SetCargoStationPayload,
        )

        /** Only from whoever has that port open. */
        fun handle(player: ServerPlayer, payload: SetCargoStationPayload) {
            val menu = player.containerMenu as? CargoPortMenu ?: return
            if (menu.containerId != payload.containerId || !menu.stillValid(player)) return
            menu.portEntity?.setWorksAt(payload.dock, payload.works)
        }
    }
}
