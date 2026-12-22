package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.LocomotionContent
import co.voik.agesandtheart.optics.SlottedCrystal
import net.minecraft.client.color.block.BlockTintSource
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.Property

/** The rime crystal slotted into a detector, in its colour; each loader hands [register] its own registrar. */
object DetectorTint : BlockTintSource {
    private const val UNTINTED = 0xFFFFFF
    private const val ALPHA = 0xFF shl 24

    override fun color(state: BlockState): Int = (state.getValue(SlottedCrystal.CRYSTAL).colour?.tint ?: UNTINTED) or ALPHA

    override fun relevantProperties(): Set<Property<*>> = setOf(SlottedCrystal.CRYSTAL)

    fun register(registrar: (List<BlockTintSource>, Block) -> Unit) {
        registrar(listOf(this), LocomotionContent.DETECTOR_BLOCK)
    }
}
