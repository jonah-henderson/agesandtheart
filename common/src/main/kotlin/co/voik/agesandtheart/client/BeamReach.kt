package co.voik.agesandtheart.client

import co.voik.agesandtheart.optics.Beam
import net.minecraft.client.Minecraft
import net.minecraft.core.SectionPos
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.phys.AABB

/** From how far a block throwing light is drawn, and how far from it its light may be, for the renderers that draw one. */
object BeamReach {
    /** As far as the player sees at all, as vanilla has its beacon's beam: light shows from far off, and ends far from its block. */
    fun viewDistance(): Int = SectionPos.sectionToBlockCoord(Minecraft.getInstance().options.effectiveRenderDistance)

    /** A box round all the light [blockEntity] may throw as far as [reach] any way, turned or not, and what glows at its end. */
    fun boundsAround(blockEntity: BlockEntity, reach: Double = Beam.LASER_RANGE.toDouble()): AABB =
        AABB(blockEntity.blockPos).inflate(reach + GLOWS_PAST_THE_END)

    private const val GLOWS_PAST_THE_END = 1.0
}
