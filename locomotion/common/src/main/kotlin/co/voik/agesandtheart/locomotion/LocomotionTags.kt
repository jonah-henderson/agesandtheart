package co.voik.agesandtheart.locomotion

import net.minecraft.core.registries.Registries
import net.minecraft.tags.TagKey
import net.minecraft.world.level.block.Block

/** The companion's tags. */
object LocomotionTags {
    /** Blocks a rider sits on when they are part of a car: Create's seats, where Create is there. */
    val CAR_SEATS: TagKey<Block> = TagKey.create(Registries.BLOCK, Locomotion.id("car_seats"))

    /** Blocks a car standing as blocks may not be taken up with: the loaders' blocks that may not be moved, and any a pack adds. */
    val DOES_NOT_MOVE: TagKey<Block> = TagKey.create(Registries.BLOCK, Locomotion.id("does_not_move"))
}
