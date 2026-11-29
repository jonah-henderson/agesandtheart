package co.voik.agesandtheart.client.ui

import co.voik.agesandtheart.location
import co.voik.agesandtheart.station.MachineNeed
import co.voik.agesandtheart.station.NeedMet
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.network.chat.CommonComponents
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.util.Mth
import net.minecraft.util.Util

/**
 * A column of lamps, one for each need of a machine run by what stands beside it (design §7.1.2), on a dark plate
 * recessed into the panel. A lamp is dark while its need is missing, lit when it is met, lit in the supercharged
 * colour for supercharged power, and weak and flickering when a near miss stands in for it. Hovering one says what
 * counts.
 *
 * [readings] is read every frame, since a machine's needs reach its screen as data slots after the screen is built;
 * the plate is sized to them as it is drawn. [superchargedDoes] is the machine's own line on what supercharging does.
 */
class RequirementsPanel(
    x: Int,
    y: Int,
    private val superchargedDoes: Component? = null,
    private val readings: () -> List<Pair<MachineNeed, NeedMet>>,
) : AbstractWidget(x, y, WIDTH, 0, CommonComponents.EMPTY) {

    override fun extractWidgetRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
        val needs = readings()
        height = heightFor(needs.size)
        if (needs.isEmpty()) return
        drawPlate(graphics, Rect(x, y, width, height))
        needs.forEachIndexed { index, (need, met) ->
            val lamp = lampAt(index)
            graphics.blitSprite(RenderPipelines.GUI_TEXTURED, spriteFor(need, met), lamp.x, lamp.y, lamp.width, lamp.height, tintFor(met, index))
            if (lamp.contains(mouseX.toDouble(), mouseY.toDouble())) graphics.setComponentTooltipForNextFrame(Minecraft.getInstance().font, saying(need, met), mouseX, mouseY)
        }
    }

    /** Reports rather than accepts, so it never takes a click from anything beneath it. */
    override fun isMouseOver(mouseX: Double, mouseY: Double): Boolean = false

    override fun updateWidgetNarration(output: NarrationElementOutput) = Unit

    private fun lampAt(index: Int): Rect =
        Rect(x + EDGE + Palette.SLOT_INSET, y + EDGE + Palette.SLOT_INSET + index * Palette.SLOT, Palette.ITEM, Palette.ITEM)

    /** A slot's recess, with the dark of an unlit lamp where a slot has its grey. */
    private fun drawPlate(graphics: GuiGraphicsExtractor, at: Rect) {
        graphics.fill(at.x, at.y, at.right, at.bottom, Palette.HIGHLIGHT)
        graphics.fill(at.x, at.y, at.right - EDGE, at.bottom - EDGE, Palette.WELL_EDGE)
        graphics.fill(at.x + EDGE, at.y + EDGE, at.right - EDGE, at.bottom - EDGE, PLATE)
    }

    private fun spriteFor(need: MachineNeed, met: NeedMet): Identifier =
        if (met == NeedMet.SUPERCHARGED) SUPERCHARGED_POWER else SPRITES.getValue(need)

    private fun tintFor(met: NeedMet, index: Int): Int = when (met) {
        NeedMet.MISSING -> UNLIT
        NeedMet.WRONGLY -> greyAt(flickeringBrightness(index))
        NeedMet.MET, NeedMet.SUPERCHARGED -> LIT
    }

    /**
     * A failing bulb: a weak glow wavering from moment to moment, and now and then dropping out. Each lamp keeps its
     * own phase, so two near misses do not flicker together.
     */
    private fun flickeringBrightness(index: Int): Float {
        val moment = Util.getMillis() / FLICKER_MILLIS + index * LAMP_PHASE
        val noise = (moment * SCRAMBLER).ushr(NOISE_SHIFT).toFloat() / NOISE_MASK
        val dropsOut = noise < DROP_OUT_CHANCE
        return if (dropsOut) UNLIT_BRIGHTNESS else Mth.lerp(noise, WEAKEST, WEAK)
    }

    private fun saying(need: MachineNeed, met: NeedMet): List<Component> {
        val name = Component.translatable("$NEED_KEY.${need.serializedName}")
        val stands = Component.translatable("$NEED_KEY.${met.name.lowercase()}")
        val heading = Component.translatable("$NEED_KEY.heading", name, stands)
        val counts = Component.translatable("$NEED_KEY.${need.serializedName}.counts").withStyle(ChatFormatting.GRAY)
        val more = when (met) {
            NeedMet.WRONGLY -> listOf(Component.translatable("$NEED_KEY.${need.serializedName}.wrongly"))
            NeedMet.SUPERCHARGED -> listOfNotNull(superchargedDoes)
            NeedMet.MISSING, NeedMet.MET -> emptyList()
        }
        return listOf(heading, counts) + more
    }

    companion object {
        /** A slot's width and a pixel of recess either side, so the lamps pitch as slots do. */
        const val WIDTH = Palette.SLOT + 2 * 1

        /** Where a machine's screen puts the plate's top: under the title, where vanilla's first row of slots begins. */
        const val TOP = 17

        private const val EDGE = 1

        /** How tall a plate for [needs] lamps is. */
        fun heightFor(needs: Int): Int = if (needs == 0) 0 else needs * Palette.SLOT + 2 * EDGE

        private const val NEED_KEY = "need.agesandtheart"

        private val PLATE = 0xFF262626.toInt()
        private val LIT = 0xFFFFFFFF.toInt()
        private const val UNLIT_BRIGHTNESS = 0.22f
        private val UNLIT = greyAt(UNLIT_BRIGHTNESS)

        private const val WEAKEST = 0.38f
        private const val WEAK = 0.62f
        private const val DROP_OUT_CHANCE = 0.12f
        private const val FLICKER_MILLIS = 70L
        private const val LAMP_PHASE = 7919L
        private const val NOISE_MASK = 0xFFFF

        /** Fibonacci hashing's multiplier: neighbouring moments land far apart in the top bits. */
        private const val SCRAMBLER = -0x61c8864680b583ebL
        private const val NOISE_SHIFT = 48

        private val SPRITES: Map<MachineNeed, Identifier> = MachineNeed.entries.associateWith { "need/${it.serializedName}".location() }
        private val SUPERCHARGED_POWER: Identifier = "need/power_supercharged".location()

        private fun greyAt(brightness: Float): Int {
            val channel = (brightness.coerceIn(0f, 1f) * MAX_CHANNEL).toInt()
            return OPAQUE or (channel shl RED_SHIFT) or (channel shl GREEN_SHIFT) or channel
        }

        private const val MAX_CHANNEL = 255
        private const val OPAQUE = 0xFF shl 24
        private const val RED_SHIFT = 16
        private const val GREEN_SHIFT = 8
    }
}
