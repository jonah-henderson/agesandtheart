package co.voik.agesandtheart.client.sound

import net.minecraft.util.Mth

/**
 * How a sound of the sky carries to where the listener stands: the share of it the cover over them lets through,
 * read from how open the sky is there (`open`, from none of it to all of it), and the share heard with their head
 * under water.
 *
 * **Nothing of the sky is heard deep underground unless it says so.** Every way of carrying but [ThroughTheGround]
 * is gone where no sky light is left, so a cave far below a storm is quiet; only what shakes the world says otherwise.
 */
sealed interface Carrying {

    fun shareAt(open: Float): Float

    val underWater: Float get() = SILENT

    /** As loud as the sky is open: all of it in the open, less under each block of cover, none with no sky left. */
    data object Open : Carrying {
        override fun shareAt(open: Float): Float = open
    }

    /**
     * What a roof leaves of the wind outside, the other half of [Open]'s pair, the two crossfaded by the sky: all of it
     * under a roof, fading away below [HEARD_DOWN_TO] to none at all where no sky light is left.
     */
    data object Sheltered : Carrying {
        override fun shareAt(open: Float): Float = (ALL_OF_IT - open) * reachesIn(open)
    }

    /** Heard through a roof at [muffled] of its loudness, but not through the ground: it fades as [Sheltered] does. */
    data class ThroughARoof(val muffled: Float) : Carrying {
        override fun shareAt(open: Float): Float = (muffled + (ALL_OF_IT - muffled) * open) * reachesIn(open)
    }

    /** Heard at [muffled] of its loudness under any cover however deep, and a little under water. */
    data class ThroughTheGround(val muffled: Float) : Carrying {
        override fun shareAt(open: Float): Float = muffled + (ALL_OF_IT - muffled) * open

        override val underWater: Float get() = UNDER_WATER
    }
}

/** How much of what is heard under cover still reaches in with [open] of the sky over the listener. */
private fun reachesIn(open: Float): Float = Mth.smoothstep((open / HEARD_DOWN_TO).coerceIn(SILENT, ALL_OF_IT))

/** Sky light's share under which a sound heard under cover fades away, to none at all with no sky light left. */
private const val HEARD_DOWN_TO = 6.0f / 15.0f

private const val UNDER_WATER = 0.15f
private const val SILENT = 0.0f
private const val ALL_OF_IT = 1.0f
