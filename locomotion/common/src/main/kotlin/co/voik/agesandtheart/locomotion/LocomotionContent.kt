package co.voik.agesandtheart.locomotion

import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.MobCategory

object LocomotionContent {
    private val RAIL_CAR_ID: Identifier = Locomotion.id("rail_car")

    private const val CAR_WIDTH = 2.4f
    private const val CAR_HEIGHT = 2.6f

    /** Far enough that the track drawn with it is seen from all along it. */
    private const val CAR_TRACKING_CHUNKS = 32

    val RAIL_CAR: EntityType<RailCar> = EntityType.Builder
        .of({ type, level -> RailCar(type, level) }, MobCategory.MISC)
        .noLootTable()
        .noSummon()
        .fireImmune()
        .sized(CAR_WIDTH, CAR_HEIGHT)
        .clientTrackingRange(CAR_TRACKING_CHUNKS)
        .noUpdateInterval()
        .build(ResourceKey.create(Registries.ENTITY_TYPE, RAIL_CAR_ID))

    val entities: List<Pair<Identifier, EntityType<*>>> = listOf(RAIL_CAR_ID to RAIL_CAR)
}
