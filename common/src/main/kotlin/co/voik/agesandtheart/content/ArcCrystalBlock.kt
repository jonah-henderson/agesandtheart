package co.voik.agesandtheart.content

import co.voik.agesandtheart.AgeConfig
import net.minecraft.core.BlockPos
import net.minecraft.util.RandomSource
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.IntegerProperty

/**
 * A block of arc crystal, and **how much charge a bolt left in it** (design §7.1.2).
 *
 * **The charge is a block state rather than a block entity**, for the reason `Wounds` gave up its own: a
 * player stacks these by the dozen, and an object in memory and a record in chunk NBT per block is a
 * ceiling on how big a pile can be. Sixteen states is a cheap price for a pile of any size.
 *
 * **A charged crystal is worth two**, and that one rule is the whole of what the lightning buys: every
 * machine it feeds reads its supply through [Arcs.worthOf], so a bolt doubles the force of whatever
 * was already built — the pull, the push and the bite together — without any of them being told about
 * lightning.
 */
class ArcCrystalBlock(properties: Properties) : Block(properties) {

    init {
        registerDefaultState(stateDefinition.any().setValue(CHARGE, FLAT))
    }


    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(CHARGE)
    }

    /** A charged block sparks — see [ArcSparks]. */
    override fun animateTick(state: BlockState, level: Level, pos: BlockPos, random: RandomSource) {
        if (state.getValue(CHARGE) > FLAT) ArcSparks.around(level, pos, random)
    }

    companion object {

        /** How many charges are left in this block, each spent by one use ([Arcs.spendACharge]). */
        val CHARGE: IntegerProperty = IntegerProperty.create("charge", FLAT, MOST_CHARGES)

        /** What an uncharged block holds. */
        const val FLAT = 0

        /** The most charges a block can hold, and so the most a server may set [fullCharge] to. */
        const val MOST_CHARGES = 15

        /** What a bolt fills a block to, and what a supercharged block is crafted holding (design §7.1.2). */
        fun fullCharge(): Int = AgeConfig.chargesInABlock.get()

        /** What a charged block counts as against an ordinary one — see the class note. */
        const val CHARGED_IS_WORTH = 2
        const val ORDINARY_IS_WORTH = 1
    }
}
