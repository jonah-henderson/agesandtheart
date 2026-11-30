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
import net.minecraft.util.ARGB
import net.minecraft.util.Mth
import net.minecraft.util.Util

/**
 * A row of lamps, one for each need of a machine run by what stands beside it (design §7.1.2), on a raised strip
 * floating just above the machine's panel at [panelLeft], [panelTop], flush with its left edge. A lamp is an empty
 * groove while its need is missing, filled with the need's colour when it is met, the bright bolt for supercharged
 * power, and a faint flickering glow round its inside edge when a near miss stands in for it. Hovering one says what
 * counts.
 *
 * [readings] is read every frame, since a machine's needs reach its screen as data slots after the screen is built;
 * the strip is sized to them as it is drawn. [superchargedDoes] is the machine's own line on what supercharging does.
 */
class RequirementsPanel(
    panelLeft: Int,
    panelTop: Int,
    private val superchargedDoes: Component? = null,
    private val readings: () -> List<Pair<MachineNeed, NeedMet>>,
) : AbstractWidget(panelLeft, panelTop - ABOVE, 0, HEIGHT, CommonComponents.EMPTY) {

    override fun extractWidgetRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
        val needs = readings()
        width = widthFor(needs.size)
        if (needs.isEmpty()) return
        PanelSurface.RAISED.draw(graphics, Rect(x, y, width, height))
        needs.forEachIndexed { index, (need, met) ->
            val lamp = lampAt(index)
            fun draw(sprite: Identifier, tint: Int) =
                graphics.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, lamp.x, lamp.y, LAMP, LAMP, tint)
            draw(GROOVES.getValue(need), UNTINTED)
            when (met) {
                NeedMet.MISSING -> Unit
                NeedMet.WRONGLY -> draw(GLOWS.getValue(need), ARGB.color(Mth.floor(flickerAt(index) * OPAQUE), nearMissColourOf(need)))
                NeedMet.MET -> draw(FILLS.getValue(need), metColourOf(need))
                NeedMet.SUPERCHARGED -> draw(SUPERCHARGED_POWER, UNTINTED)
            }
            if (lamp.contains(mouseX.toDouble(), mouseY.toDouble())) graphics.setComponentTooltipForNextFrame(Minecraft.getInstance().font, saying(need, met), mouseX, mouseY)
        }
    }

    /** Reports rather than accepts, so it never takes a click from anything beneath it. */
    override fun isMouseOver(mouseX: Double, mouseY: Double): Boolean = false

    /** Whether a point is on the strip, which a screen counts as on itself rather than outside it. */
    fun covers(mouseX: Double, mouseY: Double): Boolean = width > 0 && Rect(x, y, width, height).contains(mouseX, mouseY)

    override fun updateWidgetNarration(output: NarrationElementOutput) = Unit

    private fun lampAt(index: Int): Rect = Rect(x + INSET + index * PITCH, y + INSET, LAMP, LAMP)

    /**
     * A failing emergency light: a glow wavering from moment to moment, and now and then dropping almost out. Each lamp
     * keeps its own phase, so two near misses do not flicker together.
     */
    private fun flickerAt(index: Int): Float {
        val moment = Util.getMillis() / FLICKER_MILLIS + index * LAMP_PHASE
        val noise = (moment * SCRAMBLER).ushr(NOISE_SHIFT).toFloat() / NOISE_MASK
        val dropsOut = noise < DROP_OUT_CHANCE
        return if (dropsOut) DROPPED else Mth.lerp(noise, DIMMEST, BRIGHTEST)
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
        /** A lamp's sprite: a 10 by 10 shape and the pixel of groove round it (`scripts/ui/need_lamps.py`). */
        private const val LAMP = 12
        private const val BETWEEN_LAMPS = 2
        private const val PITCH = LAMP + BETWEEN_LAMPS
        private const val INSET = Palette.BORDER + 1

        /** Between the strip and the panel under it, as between a recipe strip and its screen. */
        private const val GAP = 2

        const val HEIGHT = INSET + LAMP + INSET

        /** How far above a panel's top the strip reaches. */
        const val ABOVE = GAP + HEIGHT

        /** How wide a strip for [needs] lamps is. */
        fun widthFor(needs: Int): Int = if (needs == 0) 0 else INSET + needs * PITCH - BETWEEN_LAMPS + INSET

        private const val NEED_KEY = "need.agesandtheart"

        private fun metColourOf(need: MachineNeed): Int = when (need) {
            MachineNeed.POWER -> 0xFF66B65A
            MachineNeed.HEAT -> 0xFFD28B4B
            MachineNeed.COLD -> 0xFF96C3D2
            MachineNeed.GRINDSTONE -> 0xFFB19A79
            MachineNeed.WATER -> 0xFF5E7FC2
            MachineNeed.LIGHT -> 0xFFD2BA65
        }.toInt()

        /** The glow of a near miss: redstone's red for power, and each other need's own colour, brighter. */
        private fun nearMissColourOf(need: MachineNeed): Int = when (need) {
            MachineNeed.POWER -> 0xFF2828
            MachineNeed.HEAT -> 0xFF8A1F
            MachineNeed.COLD -> 0x9BE7FF
            MachineNeed.GRINDSTONE -> 0xC9A26B
            MachineNeed.WATER -> 0x3F76E4
            MachineNeed.LIGHT -> 0xFFD84A
        }

        private val UNTINTED = 0xFFFFFFFF.toInt()
        private const val OPAQUE = 255f

        private const val DIMMEST = 0.55f
        private const val BRIGHTEST = 1f
        private const val DROPPED = 0.2f
        private const val DROP_OUT_CHANCE = 0.12f
        private const val FLICKER_MILLIS = 70L
        private const val LAMP_PHASE = 7919L
        private const val NOISE_MASK = 0xFFFF

        /** Fibonacci hashing's multiplier: neighbouring moments land far apart in the top bits. */
        private const val SCRAMBLER = -0x61c8864680b583ebL
        private const val NOISE_SHIFT = 48

        private fun spritesFor(suffix: String): Map<MachineNeed, Identifier> =
            MachineNeed.entries.associateWith { "need/${it.serializedName}$suffix".location() }

        private val GROOVES = spritesFor("")
        private val FILLS = spritesFor("_fill")
        private val GLOWS = spritesFor("_glow")
        private val SUPERCHARGED_POWER: Identifier = "need/power_supercharged".location()
    }
}
