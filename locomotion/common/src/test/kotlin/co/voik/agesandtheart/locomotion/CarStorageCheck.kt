package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.ItemsHeld
import co.voik.agesandtheart.locomotion.body.JoinedBlockEntities
import co.voik.agesandtheart.locomotion.body.Squared
import io.kotest.core.spec.style.FunSpec
import net.minecraft.SharedConstants
import net.minecraft.core.BlockPos
import net.minecraft.core.RegistryAccess
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.server.Bootstrap
import net.minecraft.world.level.block.Rotation

/** What a car's storage keeps as it moves: a vault's blocks still name their controller, and items are seen in what they saved. */
class CarStorageCheck : FunSpec({
    SharedConstants.tryDetectVersion()
    Bootstrap.bootStrap()

    /** A two-block vault saved where it stood, its controller at [controller] holding [held]. */
    fun vaultAt(controller: BlockPos, other: BlockPos, held: String): Map<BlockPos, CompoundTag> {
        fun saved(isController: Boolean) = CompoundTag().also {
            it.store("Controller", BlockPos.CODEC, controller)
            if (isController) it.putString("Held", held)
        }
        return mapOf(controller to saved(isController = true), other to saved(isController = false))
    }
    fun controllerIn(saved: CompoundTag) = saved.read("Controller", BlockPos.CODEC).orElse(null)

    test("a vault carried off and set down elsewhere names its controller where it now stands, and knows each block's place") {
        val leaving = Squared(BlockPos(100, 64, 100), Rotation.NONE)
        val stood = vaultAt(BlockPos(101, 64, 100), BlockPos(102, 64, 100), held = "cargo")
        val carried = JoinedBlockEntities.inTheCar(stood, leaving).mapKeys { (at, _) -> leaving.cellOf(at) }
        check(carried.values.all { controllerIn(it) == BlockPos(1, 0, 0) }) { "${carried.values.map(::controllerIn)}" }
        val arriving = Squared(BlockPos(-40, 70, 12), Rotation.NONE)
        val setDown = JoinedBlockEntities.inTheWorld(carried, arriving)
        check(setDown.values.all { controllerIn(it) == BlockPos(-39, 70, 12) }) { "${setDown.values.map(::controllerIn)}" }
        for ((cell, saved) in setDown) {
            check(saved.read("LastKnownPos", BlockPos.CODEC).orElse(null) == arriving.worldOf(cell)) { "$cell" }
        }
    }

    test("a vault set down turned has its lowest corner for a controller, holding what the controller held") {
        val carried = mapOf(
            BlockPos(1, 0, 0) to CompoundTag().also { it.store("Controller", BlockPos.CODEC, BlockPos(1, 0, 0)); it.putString("Held", "cargo") },
            BlockPos(2, 0, 0) to CompoundTag().also { it.store("Controller", BlockPos.CODEC, BlockPos(1, 0, 0)) },
        )
        val turned = Squared(BlockPos(0, 64, 0), Rotation.CLOCKWISE_180)
        val setDown = JoinedBlockEntities.inTheWorld(carried, turned).mapKeys { (cell, _) -> turned.worldOf(cell) }
        val lowest = setDown.keys.minWith(compareBy({ it.x }, { it.y }, { it.z }))
        check(setDown.values.all { controllerIn(it) == lowest }) { "${setDown.values.map(::controllerIn)} for $lowest" }
        check(setDown.getValue(lowest).getString("Held").orElse("") == "cargo") { "${setDown}" }
    }

    test("items are seen in any storage's saved data, and an empty one holds none") {
        val registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY)
        val stack = CompoundTag().also { it.putString("id", "minecraft:cobblestone"); it.putInt("count", 12); it.putInt("Slot", 0) }
        val vanilla = CompoundTag().also { it.put("Items", ListTag().also { list -> list.add(stack) }) }
        val nested = CompoundTag().also { it.put("Inventory", CompoundTag().also { inner -> inner.put("Items", ListTag().also { list -> list.add(stack.copy()) }) }) }
        val empty = CompoundTag().also { it.put("Items", ListTag()) }
        val notAnItem = CompoundTag().also { it.putString("id", "agesandtheart_locomotion:nothing_of_the_sort") }
        check(ItemsHeld.anyIn(vanilla, registries)) { "a chest's" }
        check(ItemsHeld.anyIn(nested, registries)) { "a vault's, nested" }
        check(!ItemsHeld.anyIn(empty, registries)) { "an empty one's" }
        check(!ItemsHeld.anyIn(notAnItem, registries)) { "something named that is no item" }
    }
})
