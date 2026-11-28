package co.voik.agesandtheart.worldgen

import net.minecraft.world.level.levelgen.Aquifer
import net.minecraft.world.level.levelgen.Beardifier
import net.minecraft.world.level.levelgen.NoiseChunk
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings
import net.minecraft.world.level.levelgen.RandomState
import net.minecraft.world.level.levelgen.blending.Blender
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume
import kotlin.math.floor

/**
 * A [NoiseChunk] whose water table is [laidOver] the one vanilla builds: vanilla's fill and its carvers both ask the
 * water table through [aquifer], so what this answers is what both lay.
 */
open class AgeNoiseChunk(
    randomState: RandomState,
    beardifier: Beardifier?,
    settings: NoiseGeneratorSettings,
    globalFluidPicker: Aquifer.FluidPicker,
    blender: Blender,
    volume: DensityVolume,
    laidOver: WaterTableOver,
) : NoiseChunk(randomState, beardifier, settings, globalFluidPicker, blender, volume) {

    /** A water table laid over vanilla's, told where the router puts each column's surface before the fill lays it. */
    fun interface WaterTableOver {
        fun over(vanillas: Aquifer, preliminarySurfaceAt: (worldX: Int, worldZ: Int) -> Int): Aquifer
    }

    private val surfaceLevel = settings.noiseRouter().chunkSurfaceLevel()

    private val waterTable: Aquifer = laidOver.over(super.aquifer(), ::preliminarySurfaceAt)

    override fun aquifer(): Aquifer = waterTable

    /** The router's preliminary surface where the column stands, as vanilla's surface rules read it. */
    private fun preliminarySurfaceAt(worldX: Int, worldZ: Int): Int {
        val bound = super.cachingSamplers().get(surfaceLevel)
        return floor(bound.sampler().sampleValue(bound.context(), worldX, 0, worldZ).toDouble()).toInt()
    }

    companion object {
        val VANILLAS_OWN = WaterTableOver { vanillas, _ -> vanillas }
    }
}
