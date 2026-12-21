package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.cargo.CargoTransfer
import net.minecraft.resources.Identifier
import net.minecraft.server.MinecraftServer

object Locomotion {
    const val MOD_ID = "agesandtheart_locomotion"

    fun id(path: String): Identifier = Identifier.fromNamespaceAndPath(MOD_ID, path)

    /** Everything the companion does each server tick, which each loader calls from its own tick event. */
    fun serverTick(server: MinecraftServer) {
        server.allLevels.forEach { RailLines.of(it).tick(it) }
        server.allLevels.forEach(CargoTransfer::tick)
        LinesTold.tick(server)
    }

    fun serverStopped() {
        LinesTold.forget()
        TrackLaying.forget()
        TransferLaying.forget()
    }
}
