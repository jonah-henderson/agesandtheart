package co.voik.agesandtheart.locomotion

import net.minecraft.core.registries.Registries
import net.minecraft.tags.TagKey
import net.minecraft.world.level.block.Block

/** The companion's tags. */
object LocomotionTags {
    /** Blocks a rider sits on when they are part of a car: Create's seats, where Create is there. */
    val CAR_SEATS: TagKey<Block> = TagKey.create(Registries.BLOCK, Locomotion.id("car_seats"))
}
