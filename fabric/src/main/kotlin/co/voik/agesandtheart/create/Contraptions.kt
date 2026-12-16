package co.voik.agesandtheart.create

import co.voik.agesandtheart.compat.CarriedStructure
import co.voik.agesandtheart.compat.CarriedStructures
import com.zurrtum.create.client.content.contraptions.ContraptionHandlerClient
import com.zurrtum.create.content.contraptions.AbstractContraptionEntity
import com.zurrtum.create.content.contraptions.Contraption
import com.zurrtum.create.content.contraptions.ContraptionHandler
import com.zurrtum.create.content.trains.entity.CarriageContraption
import com.zurrtum.create.content.trains.entity.CarriageContraptionEntity
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.Level
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/**
 * Create's contraptions, trains among them, as structures being carried ([CarriedStructures]).
 *
 * Asked of Create's own list of those loaded rather than of the level, which finds an entity by where its anchor is and
 * so misses a long contraption reaching in from far off.
 *
 * Loaded only with Create Fly installed.
 */
object Contraptions : CarriedStructures.Source {

    fun makeKnown() {
        CarriedStructures.knownFrom(this)
        ServerEntityEvents.ENTITY_LOAD.register { entity, _ -> if (entity is CarriageContraptionEntity) bringUpToDate(entity) }
    }

    /**
     * Gives [arriving], one half of a carriage come out of a portal, its blocks as the half still going in has them.
     *
     * Create makes it from what the carriage last saved, which is how it was when it was assembled or last unloaded: a
     * capacitor drained since would be full again, and a descriptive book would forget the Age it had opened.
     */
    private fun bringUpToDate(arriving: CarriageContraptionEntity) {
        val arrivingBlocks = arriving.contraption?.blocks ?: return
        val before = copiesOf(arriving).firstOrNull { it !== arriving }?.contraption?.blocks ?: return
        for ((at, block) in before) {
            val stale = arrivingBlocks[at] ?: continue
            if (stale.state() != block.state()) arriving.setBlock(at, block) else arrivingBlocks[at] = block
        }
    }

    /** [carrier], and where it is a carriage part way through a portal, the half of it on the other side too. */
    private fun copiesOf(carrier: AbstractContraptionEntity): List<AbstractContraptionEntity> {
        val carriage = (carrier as? CarriageContraptionEntity)?.carriage ?: return listOf(carrier)
        return buildList { carriage.forEachPresentEntity { if (it.contraption != null) add(it) } }.ifEmpty { listOf(carrier) }
    }

    override fun near(level: Level, box: AABB, moment: Float): List<CarriedStructure> {
        val loaded = if (level.isClientSide) ContraptionHandlerClient.loadedContraptions else ContraptionHandler.loadedContraptions
        return loaded.get(level).values.mapNotNull { it.get() }
            .filter { it.isAlive && it.boundingBox.intersects(box) }
            .mapNotNull { carriedBy(it, moment) }
    }

    override fun carriedBy(entity: Entity, moment: Float): CarriedStructure? =
        (entity as? AbstractContraptionEntity)?.let { carrier -> carrier.contraption?.let { OnAContraption(carrier, it, moment) } }

    private class OnAContraption(
        override val carrier: AbstractContraptionEntity,
        private val contraption: Contraption,
        private val moment: Float,
    ) : CarriedStructure {
        /** Those on this side, where it is a carriage part way through a portal and has the rest on the other. */
        override val blocks: Map<BlockPos, StructureBlockInfo> by lazy {
            val isPartWayThroughAPortal = (contraption as? CarriageContraption)?.notInPortal() == false
            if (isPartWayThroughAPortal) contraption.blocks.filterKeys { !contraption.isHiddenInPortal(it) } else contraption.blocks
        }

        /** How far behind where it will be at the end of the tick it is: Create turns it part way, but never moves it so. */
        private val behind: Vec3 =
            if (moment == CarriedStructures.NOW) Vec3.ZERO else carrier.getPosition(moment).subtract(carrier.position())

        override fun toTheWorld(here: Vec3): Vec3 = carrier.toGlobalVector(here, moment).add(behind)

        override fun fromTheWorld(there: Vec3): Vec3 = carrier.toLocalVector(there.subtract(behind), moment)

        override fun replace(block: StructureBlockInfo, seen: Boolean) {
            for (copy in copiesOf(carrier)) {
                if (seen) copy.setBlock(block.pos(), block) else copy.contraption?.blocks?.put(block.pos(), block)
            }
        }
    }
}
