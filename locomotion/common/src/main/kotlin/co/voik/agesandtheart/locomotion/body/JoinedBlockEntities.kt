package co.voik.agesandtheart.locomotion.body

import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.world.level.levelgen.structure.BoundingBox

/**
 * Block entities joined into one by naming a controller among them, as Create's item vaults and fluid tanks are: what each
 * saved names its controller as a place, which a car keeps as a cell of its own and puts back in the world where it is set
 * down, as Create's contraptions do. Where the car is turned, the controller becomes the lowest corner again, taking what
 * the old one held, and each knows itself where it now stands, so none takes itself for moved and comes apart.
 */
object JoinedBlockEntities {
    private const val CONTROLLER = "Controller"
    private const val LAST_KNOWN_AT = "LastKnownPos"

    /** [data], saved by block entities at world places, with their controllers named as the cells [squared] makes of them. */
    fun inTheCar(data: Map<BlockPos, CompoundTag>, squared: Squared): Map<BlockPos, CompoundTag> = data.mapValues { (_, saved) ->
        val controller = controllerOf(saved) ?: return@mapValues saved
        saved.copy().also { it.store(CONTROLLER, BlockPos.CODEC, squared.cellOf(controller)) }
    }

    /** [data], kept by cell, as block entities set down where [squared] puts the car would save it. */
    fun inTheWorld(data: Map<BlockPos, CompoundTag>, squared: Squared): Map<BlockPos, CompoundTag> {
        val joined = data.entries.mapNotNull { (cell, saved) -> controllerOf(saved)?.let { cell to it } }.groupBy({ it.second }, { it.first })
        val placed = data.toMutableMap()
        for ((controllerCell, cells) in joined) {
            val members = (cells + controllerCell).distinct().filter { it in data }
            val corners = BoundingBox.encapsulatingPositions(members.map(squared::worldOf)).orElse(null) ?: continue
            val controllerAt = BlockPos(corners.minX(), corners.minY(), corners.minZ())
            val newControllerCell = squared.cellOf(controllerAt)
            val held = data[controllerCell]
            val heldThere = data[newControllerCell]
            if (newControllerCell != controllerCell && held != null && heldThere != null) {
                placed[newControllerCell] = held
                placed[controllerCell] = heldThere
            }
            for (cell in members) {
                val saved = placed[cell]?.copy() ?: continue
                saved.store(CONTROLLER, BlockPos.CODEC, controllerAt)
                saved.store(LAST_KNOWN_AT, BlockPos.CODEC, squared.worldOf(cell))
                placed[cell] = saved
            }
        }
        return placed
    }

    private fun controllerOf(saved: CompoundTag): BlockPos? = saved.read(CONTROLLER, BlockPos.CODEC).orElse(null)
}
