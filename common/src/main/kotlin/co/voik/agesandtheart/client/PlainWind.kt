package co.voik.agesandtheart.client

import co.voik.agesandtheart.client.sound.Carrying
import co.voik.agesandtheart.client.sound.SkyLoop
import co.voik.agesandtheart.content.AgeContent
import co.voik.ephemeris.sky.LevelWind
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.util.Mth
import kotlin.random.Random

/**
 * A written wind heard where no gale or blizzard blows: the gale's open and sheltered pair made quiet, crossfaded by the
 * sky over the player as [Gales] crossfades its own, and louder the harder the wind was written. The sheltered one
 * fades away deep under cover, where no wind is heard at all, and both rise and fall together on a long swell and a
 * short flutter. A gale or a blizzard is heard instead while either blows.
 */
object PlainWind {

    val LOOPS: List<SkyLoop> by lazy {
        listOf(
            SkyLoop(AgeContent.WIND_EXPOSED, Carrying.Open) { level, _ -> loudnessIn(level) },
            SkyLoop(AgeContent.WIND_SHELTERED, Carrying.Sheltered) { level, _ -> loudnessIn(level) },
        )
    }

    /** How loud the wind is before cover takes its share, or null where a gale is heard instead or none is written. */
    private fun loudnessIn(level: ClientLevel): Float? {
        val strength = LevelWind.of(level).strength
        if (Gales.blowingIn(level) != null || strength <= 0.0f) return null
        return (QUIETEST + (LOUDEST - QUIETEST) * strength) * swellAt(level.gameTime)
    }

    /**
     * How loud the wind is now against how loud it was written, the same for both of the pair: a long swell and a short
     * flutter, each a smooth wander between loudnesses drawn at random.
     */
    private fun swellAt(gameTime: Long): Float {
        val swell = wanderAt(gameTime, SWELL_TICKS, SWELL_SALT) * SWELL
        val flutter = wanderAt(gameTime, FLUTTER_TICKS, FLUTTER_SALT) * FLUTTER
        return (ALL_OF_IT + swell + flutter).coerceAtLeast(SILENT)
    }

    /**
     * From -1 to 1, eased between values drawn about every [spanTicks] — about, since its clock runs faster and slower
     * on a wander of its own three times as slow, so no two cycles are the same length.
     */
    private fun wanderAt(gameTime: Long, spanTicks: Long, salt: Long): Float {
        val warp = valueAt(gameTime.toDouble(), spanTicks * WARP_SLOWER, salt xor WARP_SALT) * spanTicks * WARP_REACH
        return valueAt(gameTime + warp, spanTicks, salt)
    }

    /** Smooth noise from -1 to 1 over [time], a value drawn at random every [spanTicks] and eased between them. */
    private fun valueAt(time: Double, spanTicks: Long, salt: Long): Float {
        val knot = Math.floorDiv(time.toLong(), spanTicks)
        val between = ((time - knot * spanTicks) / spanTicks).coerceIn(0.0, 1.0)
        fun drawnAt(at: Long) = Random(salt xor (at * KNOT_STRIDE)).nextFloat() * 2.0f - 1.0f
        return Mth.lerp(Mth.smoothstep(between.toFloat()), drawnAt(knot), drawnAt(knot + 1))
    }

    private const val SWELL = 0.35f
    private const val SWELL_TICKS = 900L
    private const val FLUTTER = 0.15f
    private const val FLUTTER_TICKS = 80L
    private const val SWELL_SALT = 0x5357_454CL
    private const val FLUTTER_SALT = 0x464C_5554L
    private const val KNOT_STRIDE = 0x9E37_79B9L
    private const val WARP_SALT = 0x5741_5250L
    private const val WARP_SLOWER = 3L

    /** How far a cycle's clock may run ahead or behind, in cycles. */
    private const val WARP_REACH = 0.75

    /** A steady breeze, barely there, and the hardest wind a book writes: both well under a gale's quietest. */
    private const val QUIETEST = 0.05f
    private const val LOUDEST = 0.3f
    private const val SILENT = 0.0f
    private const val ALL_OF_IT = 1.0f
}
