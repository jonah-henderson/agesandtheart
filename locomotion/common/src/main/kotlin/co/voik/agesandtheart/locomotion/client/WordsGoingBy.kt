package co.voik.agesandtheart.locomotion.client

import net.minecraft.client.gui.Font
import net.minecraft.util.Util

/**
 * Words too long for a screen, going by along it: held a while from their beginning, then moved along until they come round to
 * it again, and over. Letters are drawn whole or not at all, so only those that are on the screen.
 */
object WordsGoingBy {
    /** The part of the words on the screen, and how far from its left it begins, in the font's pixels. */
    class Seen(val words: String, val at: Float)

    private const val HELD_FOR = 2.0
    private const val PIXELS_A_SECOND = 24.0
    private const val APART = 24f
    private const val MILLIS_A_SECOND = 1000.0

    /** How long words go undrawn before they begin again when next they are, in milliseconds; and how many are kept track of. */
    private const val FORGOTTEN_AFTER = 1000L
    private const val WORDS_KEPT = 256

    private class Shown(val since: Long, val last: Long)

    private val shown = HashMap<String, Shown>()

    /** What of [words] is on a screen with [room] for them, and may run [over] its room to either side. */
    fun on(words: String, room: Float, over: Float, font: Font): List<Seen> {
        val now = Util.getMillis()
        val since = shown[words]?.takeIf { now - it.last < FORGOTTEN_AFTER }?.since ?: now
        if (shown.size > WORDS_KEPT) shown.clear()
        shown[words] = Shown(since, now)
        val round = font.width(words) + APART
        val seconds = ((now - since) / MILLIS_A_SECOND) % (HELD_FOR + round / PIXELS_A_SECOND)
        val moved = ((seconds - HELD_FOR).coerceAtLeast(0.0) * PIXELS_A_SECOND).toFloat()
        return listOf(-moved, round - moved).mapNotNull { seenFrom(it, words, room, over, font) }
    }

    /** The letters of [words], begun at [start], that are wholly on the screen. */
    private fun seenFrom(start: Float, words: String, room: Float, over: Float, font: Font): Seen? {
        val ends = generateSequence(0) { index -> if (index < words.length) words.offsetByCodePoints(index, 1) else null }.toList()
        fun reached(index: Int) = start + font.width(words.substring(0, index))
        val first = ends.firstOrNull { reached(it) >= -over } ?: return null
        val last = ends.lastOrNull { reached(it) <= room + over } ?: return null
        return if (first < last) Seen(words.substring(first, last), reached(first)) else null
    }
}
