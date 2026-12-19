package co.voik.agesandtheart.locomotion

import net.minecraft.resources.Identifier
import net.minecraft.server.MinecraftServer

object Locomotion {
    const val MOD_ID = "agesandtheart_locomotion"

    fun id(path: String): Identifier = Identifier.fromNamespaceAndPath(MOD_ID, path)

    /** Everything the companion does each server tick, which each loader calls from its own tick event. */
    fun serverTick(server: MinecraftServer) {
        server.allLevels.forEach { RailLines.of(it).tick(it) }
        LinesTold.tick(server)
    }

    fun serverStopped() {
        LinesTold.forget()
        TrackLaying.forget()
        TransferLaying.forget()
    }
}
