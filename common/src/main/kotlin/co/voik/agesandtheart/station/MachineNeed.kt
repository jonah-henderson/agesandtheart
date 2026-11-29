package co.voik.agesandtheart.station

import co.voik.agesandtheart.content.AgeContent
import co.voik.agesandtheart.content.Arcs
import co.voik.agesandtheart.location
import com.mojang.serialization.Codec
import io.netty.buffer.ByteBuf
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.Registries
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.server.level.ServerLevel
import net.minecraft.tags.TagKey
import net.minecraft.util.StringRepresentable
import net.minecraft.world.inventory.ContainerData
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.LayeredCauldronBlock
import net.minecraft.world.level.block.state.BlockState

/** How one of a machine's needs stands, as its requirements panel shows it (design §7.1.2). */
enum class NeedMet {
    MISSING,

    /** Met by a near miss, which does nothing but say what was meant: a redstone signal for power, fire for heat. */
    WRONGLY,

    MET,

    /** Power met by crystal with a charge in it, which does more and spends a charge for it. */
    SUPERCHARGED,
    ;

    val isMet: Boolean get() = this == MET || this == SUPERCHARGED
}

/**
 * Something a machine run by what stands beside it must have against one of its faces, or for power, wired to one
 * through bare copper (design §7.1.2): the stations,
 * the fusion compounder, the book lift and the astrite emitter all read their needs here, so each is met the same way
 * on every machine. Named for the compounder's recipes, which ask for them by name.
 */
enum class MachineNeed(private val key: String, private val metBy: TagKey<Block>?, private val nearlyMetBy: TagKey<Block>?) :
    StringRepresentable {
    /**
     * A block of arc crystal beside the machine or wired to it through bare copper ([Arcs.crystalWiredTo]); a redstone
     * signal is the near miss, and crystal with a charge in it supercharges.
     */
    POWER("power", null, null),

    HEAT("heat", tag("gives_heat"), tag("nearly_gives_heat")),

    COLD("cold", tag("gives_cold"), tag("nearly_gives_cold")),

    /** The grinder's wheel, which wears out ([GrindstoneWear]). */
    GRINDSTONE("grindstone", null, null),

    /** The pulper's water, a level drained each run. */
    WATER("water", null, null),

    /**
     * Light reaching an astrite emitter, by a beam at its back or through its conduit. It arrives by the optics rather
     * than standing beside the machine, so no block meets it and the emitter reads it for itself.
     */
    LIGHT("light", null, null),
    ;

    override fun getSerializedName(): String = key

    /** Whether [state] meets this need, standing where the need is looked for. */
    private fun isMetBy(state: BlockState): Boolean = when (this) {
        POWER -> state.`is`(AgeContent.ARC_CRYSTAL_BLOCK_BLOCK)
        GRINDSTONE -> state.`is`(Blocks.GRINDSTONE)
        WATER -> state.`is`(Blocks.WATER_CAULDRON)
        HEAT, COLD -> metBy?.let(state::`is`) == true
        LIGHT -> false
    }

    /** Whether a block beside any of [machine]'s blocks meets this need: the cheap half of [howMetAround]. */
    fun isMetAround(level: BlockGetter, machine: Collection<BlockPos>): Boolean = meetingAround(level, machine).isNotEmpty()

    /** How this need stands for the machine made of [machine]'s blocks, by what stands beside them. */
    fun howMetAround(level: Level, machine: Collection<BlockPos>): NeedMet {
        val meeting = meetingAround(level, machine)
        return when {
            meeting.isNotEmpty() && this == POWER && Arcs.hasACharge(level, meeting) -> NeedMet.SUPERCHARGED
            meeting.isNotEmpty() -> NeedMet.MET
            isNearlyMetAround(level, machine) -> NeedMet.WRONGLY
            else -> NeedMet.MISSING
        }
    }

    /** The blocks meeting this need for [machine]: beside it, or for power, wired to it. */
    fun meetingAround(level: BlockGetter, machine: Collection<BlockPos>): List<BlockPos> = when (this) {
        POWER -> Arcs.crystalWiredTo(level, machine).toList()
        HEAT, COLD, GRINDSTONE, WATER, LIGHT -> besides(machine).filter { isMetBy(level.getBlockState(it)) }
    }

    /** Takes what a finished run costs the block meeting this need at [at]: wear on a grindstone, a level of water. */
    fun spend(level: ServerLevel, at: BlockPos) {
        when (this) {
            GRINDSTONE -> GrindstoneWear.wearDown(level, at)
            WATER -> LayeredCauldronBlock.lowerFillLevel(level.getBlockState(at), level, at)
            POWER, HEAT, COLD, LIGHT -> Unit
        }
    }

    private fun isNearlyMetAround(level: Level, machine: Collection<BlockPos>): Boolean = when (this) {
        POWER -> machine.any(level::hasNeighborSignal)
        else -> nearlyMetBy != null && besides(machine).any { level.getBlockState(it).`is`(nearlyMetBy) }
    }

    companion object {
        val CODEC: Codec<MachineNeed> = StringRepresentable.fromEnum(MachineNeed::values)

        val STREAM_CODEC: StreamCodec<ByteBuf, MachineNeed> = ByteBufCodecs.VAR_INT.map({ entries[it] }, MachineNeed::ordinal)

        /** Every block against a face of [machine], less its own. */
        private fun besides(machine: Collection<BlockPos>): Set<BlockPos> =
            machine.flatMapTo(LinkedHashSet()) { block -> Direction.entries.map(block::relative) } - machine.toSet()
    }
}

private fun tag(name: String): TagKey<Block> = TagKey.create(Registries.BLOCK, name.location())

/**
 * How each of a machine's needs stands, as data slots for its screen: one slot a [MachineNeed], holding nothing for a
 * need the machine does not ask for and [NeedMet]'s ordinal after one otherwise.
 */
class NeedReadings(private val reading: (MachineNeed) -> NeedMet?) : ContainerData {
    override fun get(index: Int): Int = reading(MachineNeed.entries[index])?.let { it.ordinal + 1 } ?: NOT_ASKED

    override fun set(index: Int, value: Int) = Unit

    override fun getCount(): Int = MachineNeed.entries.size

    companion object {
        private const val NOT_ASKED = 0

        /** The needs [data] says the machine asks for, in order, each with how it stands. */
        fun readFrom(data: ContainerData): List<Pair<MachineNeed, NeedMet>> = MachineNeed.entries.mapNotNull { need ->
            val stored = data.get(need.ordinal)
            if (stored == NOT_ASKED) null else need to NeedMet.entries[stored - 1]
        }
    }
}
