package co.voik.agesandtheart.locomotion.body

import net.minecraft.core.BlockPos
import net.minecraft.core.registries.Registries
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.Container
import net.minecraft.world.Containers
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.phys.Vec3

/** A car's body taken apart where it is, everything it was built of and held dropped as items. */
object CarsTakenApart {
    /**
     * Each block of [body] dropped at [at] as a careful hand would take it, with silk-touch shears, so that glass comes away as
     * glass and leaves as leaves and a door's two halves drop one door; and whatever each held.
     */
    fun dropEverything(body: CarBody, at: Vec3, level: ServerLevel) {
        val droppedAt = BlockPos.containing(at)
        val tool = carefulHand(level)
        for ((cell, state) in body.blocks) {
            val blockEntity = body.blockEntities[cell]?.let { BlockEntity.loadStatic(droppedAt, state, it, level.registryAccess()) }
            for (stack in Block.getDrops(state, level, droppedAt, blockEntity, null, tool)) Block.popResource(level, droppedAt, stack)
            if (blockEntity is Container && CarriedBlocks.spillsWhenBroken(blockEntity)) Containers.dropContents(level, droppedAt, blockEntity)
        }
    }

    private fun carefulHand(level: ServerLevel): ItemStack {
        val shears = ItemStack(Items.SHEARS)
        level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(Enchantments.SILK_TOUCH).ifPresent { shears.enchant(it, 1) }
        return shears
    }
}
