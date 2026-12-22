package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.GuyWire
import co.voik.agesandtheart.locomotion.GuyWires
import co.voik.agesandtheart.locomotion.LocomotionContent
import com.mojang.blaze3d.platform.NativeImage
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.item.ItemStackRenderState
import net.minecraft.client.renderer.texture.SpriteContents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier
import net.minecraft.util.ARGB
import net.minecraft.util.RandomSource
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.WeatheringCopper.WeatherState

/**
 * The colour a guy wire is drawn: our spools' set by hand, copper's by its weathering, and any other mod's guessed from its
 * item's sprite. A coil's sprite is mostly its spool, which a mod draws alike for all its coils, so what the guess reads is
 * what this coil does not share with that mod's other coils in [GuyWires.SPOOLS]: of those pixels, the commonest colour,
 * weighted toward the lighter ones, where the wire's own shading lies.
 */
object WireColours {
    private const val IRON = 0xFF8A8A8A.toInt()
    private const val UNKNOWN = 0xFF5A5A5A.toInt()
    private val COPPER: Map<WeatherState, Int> = mapOf(
        WeatherState.UNAFFECTED to 0xFFC0694E.toInt(),
        WeatherState.EXPOSED to 0xFFA17D67.toInt(),
        WeatherState.WEATHERED to 0xFF6C9E7A.toInt(),
        WeatherState.OXIDIZED to 0xFF52A385.toInt(),
    )

    private const val OPAQUE = 128
    private const val BUCKET_SHIFT = 5
    private const val RED_WEIGHT = 0.299
    private const val GREEN_WEIGHT = 0.587
    private const val BLUE_WEIGHT = 0.114

    private val guessed = mutableMapOf<Identifier, Int>()

    fun of(wire: GuyWire): Int = when (wire.spool) {
        LocomotionContent.COPPER_WIRE_SPOOL_ID -> COPPER.getValue(wire.weather)
        LocomotionContent.IRON_WIRE_SPOOL_ID -> IRON
        else -> guessed.getOrPut(wire.spool) { guess(wire.spool) }
    }

    fun forget() {
        guessed.clear()
    }

    private fun guess(spool: Identifier): Int {
        val own = opaquePixelsOf(spool) ?: return UNKNOWN
        val siblings = BuiltInRegistries.ITEM.getTagOrEmpty(GuyWires.SPOOLS)
            .mapNotNull { it.unwrapKey().orElse(null)?.identifier() }
            .filter { it.namespace == spool.namespace && it != spool }
            .mapNotNull { opaquePixelsOf(it)?.toSet() }
        fun isSharedWithTheOthers(pixel: Int) = siblings.isNotEmpty() && siblings.count { pixel in it } * 2 >= siblings.size
        val distinctive = own.filterNot(::isSharedWithTheOthers).ifEmpty { own }
        return commonestLightColour(distinctive)
    }

    /** The bucket of like colours holding the most light, averaged. */
    private fun commonestLightColour(pixels: List<Int>): Int {
        val buckets = pixels.groupBy { pixel ->
            Triple(ARGB.red(pixel) shr BUCKET_SHIFT, ARGB.green(pixel) shr BUCKET_SHIFT, ARGB.blue(pixel) shr BUCKET_SHIFT)
        }.values
        val richest = buckets.maxBy { bucket -> bucket.sumOf(::lightnessOf) }
        fun averageOf(channel: (Int) -> Int) = richest.sumOf(channel) / richest.size
        return ARGB.color(averageOf(ARGB::red), averageOf(ARGB::green), averageOf(ARGB::blue))
    }

    private fun lightnessOf(pixel: Int): Double =
        RED_WEIGHT * ARGB.red(pixel) + GREEN_WEIGHT * ARGB.green(pixel) + BLUE_WEIGHT * ARGB.blue(pixel)

    /**
     * The opaque pixels of the first frame of [item]'s sprite, colour only, read from its texture's file since the atlas keeps
     * no copy a client may read; null where it has none to read.
     */
    private fun opaquePixelsOf(item: Identifier): List<Int>? {
        val sprite = spriteOf(item) ?: return null
        val file = sprite.name().withPath { "textures/$it.png" }
        val resource = Minecraft.getInstance().resourceManager.getResource(file).orElse(null) ?: return null
        val pixels = runCatching {
            resource.open().use { stream ->
                NativeImage.read(stream).use { image ->
                    (0..<sprite.height()).flatMap { y -> (0..<sprite.width()).map { x -> image.getPixel(x, y) } }
                }
            }
        }.getOrNull() ?: return null
        return pixels.filter { ARGB.alpha(it) >= OPAQUE }.map(ARGB::opaque).ifEmpty { null }
    }

    private fun spriteOf(item: Identifier): SpriteContents? {
        val found = BuiltInRegistries.ITEM.getOptional(item).orElse(null) ?: return null
        val state = ItemStackRenderState()
        Minecraft.getInstance().itemModelResolver.updateForTopItem(state, ItemStack(found), ItemDisplayContext.GUI, null, null, 0)
        return state.pickParticleMaterial(RandomSource.create(0L))?.sprite()?.contents()
    }
}
