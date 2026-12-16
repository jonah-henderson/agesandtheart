package co.voik.agesandtheart.client

import co.voik.agesandtheart.content.PhasmiumBlink
import co.voik.agesandtheart.location
import net.minecraft.client.DeltaTracker
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.resources.Identifier
import net.minecraft.util.ARGB
import net.minecraft.util.Mth
import kotlin.math.floor
import kotlin.math.sin

/**
 * Aiming a blink as the wearer sees it: a portal's motes drawn in from the edges of the view, and the edges tinted,
 * in phasmium's blue; all of it grey while there is nowhere to come out (Jonah). It clears over the time the portal
 * takes to put them down, so they come out of the last of it.
 *
 * A HUD layer under all the others. Each mote is wholly a matter of the time, so none is kept.
 */
object BlinkView {

    val HUD_LAYER: Identifier = "blink".location()
    private val EDGES: Identifier = "textures/misc/blink_edges.png".location()

    private val strength = EasedOverTicks(risesOver = 4, fallsOver = 8)
    private val blueness = EasedOverTicks(risesOver = 3, fallsOver = 3)
    private var ticks = 0

    fun tick(isAiming: Boolean, hasSomewhereToGo: Boolean) {
        ticks++
        // Let go, it clears in the colour it was.
        if (isAiming) blueness.tick(hasSomewhereToGo)
        strength.tick(isAiming)
    }

    fun forget() {
        strength.forget()
        blueness.forget()
    }

    fun draw(graphics: GuiGraphicsExtractor, delta: DeltaTracker) {
        val partialTick = delta.getGameTimeDeltaPartialTick(false)
        val shown = strength.at(partialTick)
        if (shown <= 0.0f) return
        val tint = ARGB.srgbLerp(blueness.at(partialTick), GREY, OPAQUE or PhasmiumBlink.PHASMIUM_BLUE)
        val width = graphics.guiWidth()
        val height = graphics.guiHeight()
        graphics.blit(
            RenderPipelines.GUI_TEXTURED, EDGES, 0, 0, 0.0f, 0.0f, width, height,
            width, height, ARGB.color(shown * EDGES_STRENGTH, tint),
        )
        for (mote in 0..<MOTES) drawMote(graphics, mote, ticks + partialTick, shown, tint)
    }

    /** The [mote]th mote: from past the view's edge, round and in, gathering speed and dwindling, then out of sight. */
    private fun drawMote(graphics: GuiGraphicsExtractor, mote: Int, at: Float, shown: Float, tint: Int) {
        val round = Mth.lerp(scattered(mote, 0, ROUND), QUICKEST, SLOWEST)
        val turn = at / round + scattered(mote, 0, PHASE)
        val which = floor(turn).toInt()
        val through = turn - which
        val drawnIn = Mth.lerp(GATHERS_SPEED, through, through * through)
        val out = Mth.lerp(drawnIn, STARTS_OUT, Mth.lerp(scattered(mote, which, ENDS), ENDS_NEAREST, ENDS_FARTHEST))
        val angle = scattered(mote, which, ANGLE) * Mth.TWO_PI + drawnIn * SWIRLS_BY
        val halfWidth = graphics.guiWidth() / 2.0f
        val halfHeight = graphics.guiHeight() / 2.0f
        val size = Mth.lerp(through, LARGEST, SMALLEST) * Mth.lerp(scattered(mote, which, SIZE), 0.6f, 1.2f)
        val alpha = shown * (sin(through * Mth.PI) * COMES_AND_GOES).coerceAtMost(1.0f) * MOTE_STRENGTH
        val lightened = ARGB.srgbLerp(scattered(mote, which, LIGHT) * LIGHTENED_BY, tint, WHITE)

        val pose = graphics.pose()
        pose.pushMatrix()
        pose.translate(
            halfWidth + Mth.cos(angle.toDouble()) * out * halfWidth,
            halfHeight + Mth.sin(angle.toDouble()) * out * halfHeight,
        )
        pose.scale(size / SPRITE_SIZE)
        graphics.blitSprite(
            RenderPipelines.GUI_TEXTURED, BlinkMotes.sprite(mote % BlinkMotes.KINDS_OF_SPECK),
            -SPRITE_SIZE / 2, -SPRITE_SIZE / 2, SPRITE_SIZE, SPRITE_SIZE, ARGB.color(alpha, lightened),
        )
        pose.popMatrix()
    }

    /** A number from nought to one, settled for a [mote] on its [round]th time in, and for what it is [of]. */
    private fun scattered(mote: Int, round: Int, of: Int): Float =
        Mth.frac(sin(mote * 12.9898 + round * 78.233 + of * 37.719) * 43758.5453).toFloat()

    private const val ROUND = 0
    private const val PHASE = 1
    private const val ANGLE = 2
    private const val ENDS = 3
    private const val SIZE = 4
    private const val LIGHT = 5

    private const val MOTES = 280

    /** How many ticks a mote takes to come in. */
    private const val QUICKEST = 14.0f
    private const val SLOWEST = 32.0f

    /** Where a mote starts and ends, one being the edge of the view. The middle is left clear to aim by. */
    private const val STARTS_OUT = 1.2f
    private const val ENDS_NEAREST = 0.35f
    private const val ENDS_FARTHEST = 0.75f

    /** How much of a mote's way in is gathered speed, against an even pace. */
    private const val GATHERS_SPEED = 0.6f

    /** How sharply a mote appears and is gone: at this, whole for two thirds of its way. */
    private const val COMES_AND_GOES = 2.0f

    /** How far round a mote goes on its way in, in radians. */
    private const val SWIRLS_BY = 0.9f

    /** In the interface's own pixels. */
    private const val LARGEST = 20.0f
    private const val SMALLEST = 7.0f
    private const val SPRITE_SIZE = 8

    private const val MOTE_STRENGTH = 0.9f
    private const val EDGES_STRENGTH = 0.55f
    private const val LIGHTENED_BY = 0.6f

    private const val GREY = 0xFF8C8C8C.toInt()
    private const val WHITE = -1
    private const val OPAQUE = 0xFF000000.toInt()
}
