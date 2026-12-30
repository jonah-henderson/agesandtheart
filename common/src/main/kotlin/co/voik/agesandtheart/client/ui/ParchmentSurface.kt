package co.voik.agesandtheart.client.ui

import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * Written-on paper: a warm off-white with a darker edge.
 *
 * The cell *is* the parchment; nothing draws a smaller page inside it.
 */
object ParchmentSurface : Decoration {
    val PARCHMENT = 0xFFE9DFC3.toInt()
    val EDGE = 0xFF8B7B55.toInt()
    val INK = 0xFF2B2118.toInt()

    /** The better inks written on the page: their bottles' colours, brightened until they read apart from [INK]. */
    val FINE_INK = 0xFF0B661C.toInt()
    val MASTERWORK_INK = 0xFFB00B0B.toInt()
    val FAINT_INK = 0xFF6B5C46.toInt()

    override fun draw(graphics: GuiGraphicsExtractor, at: Rect) {
        graphics.fill(at.x, at.y, at.right, at.bottom, EDGE)
        graphics.fill(at.x + 1, at.y + 1, at.right - 1, at.bottom - 1, PARCHMENT)
    }
}
