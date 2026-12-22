package co.voik.agesandtheart.locomotion.client

import net.minecraft.client.Minecraft
import net.minecraft.resources.Identifier
import net.minecraft.world.level.block.Block

/** The texture a part set by hand to a block's look is drawn in: the block's particle, as a texture of its own. */
object BlockTextures {
    private val known = mutableMapOf<Block, Identifier>()

    fun of(block: Block): Identifier = known.getOrPut(block) {
        val sprite = Minecraft.getInstance().modelManager.blockStateModelSet.getParticleMaterial(block.defaultBlockState()).sprite().contents().name()
        Identifier.fromNamespaceAndPath(sprite.namespace, "textures/${sprite.path}.png")
    }

    fun forget() {
        known.clear()
    }
}
