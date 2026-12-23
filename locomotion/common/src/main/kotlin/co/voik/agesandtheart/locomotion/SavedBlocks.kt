package co.voik.agesandtheart.locomotion

import com.mojang.serialization.Codec
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import org.slf4j.LoggerFactory
import java.util.function.Consumer

/**
 * Block states as Locomotion saves them, read so that a block no longer in the game, renamed or from a mod since removed,
 * reads as air rather than failing everything saved around it, as a chunk reads one.
 */
object SavedBlocks {
    private val LOG = LoggerFactory.getLogger(SavedBlocks::class.java)

    private val warnOfIt = Consumer<String> { problem -> LOG.warn("A saved block reads as air: {}", problem) }

    val STATE_OR_AIR: Codec<BlockState> = BlockState.CODEC.orElse(warnOfIt, Blocks.AIR.defaultBlockState())
}
