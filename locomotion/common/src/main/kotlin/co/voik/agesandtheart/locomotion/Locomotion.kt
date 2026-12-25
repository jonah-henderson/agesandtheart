package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.content.ConductorJoins
import co.voik.agesandtheart.locomotion.cargo.CargoTransfer
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier
import net.minecraft.server.MinecraftServer
import net.minecraft.world.level.block.Block

object Locomotion {
    const val MOD_ID = "agesandtheart_locomotion"

    /** Whether [block] is one of the companion's own. */
    fun isOurs(block: Block): Boolean = BuiltInRegistries.BLOCK.getKey(block).namespace == MOD_ID

    fun id(path: String): Identifier = Identifier.fromNamespaceAndPath(MOD_ID, path)

    /** What the companion hands Ages and the Art as it starts, which each loader calls from its own entrypoint. */
    fun setUp() {
        ConductorJoins.knownFrom(GuyWires::wiredConductorsFrom)
    }

    /** Everything the companion does each server tick, which each loader calls from its own tick event. */
    fun serverTick(server: MinecraftServer) {
        server.allLevels.forEach { RailLines.of(it).tick(it) }
        server.allLevels.forEach(CargoTransfer::tick)
        LinesTold.tick(server)
    }

    fun serverStopped() {
        LinesTold.forget()
        TrackLaying.forget()
        DetectedCars.forget(onTheClient = false)
        MovingCarCollision.forget(onTheClient = false)
    }
}
