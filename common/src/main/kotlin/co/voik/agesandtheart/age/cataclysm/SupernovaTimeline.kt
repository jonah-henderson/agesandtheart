package co.voik.agesandtheart.age.cataclysm

import co.voik.agesandtheart.age.phenomena.Inferno
import co.voik.agesandtheart.optics.BeamSegment
import net.minecraft.resources.Identifier
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level

/**
 * When each part of a supernova happens, in seconds after the explosion (design §5.3 "The supernova"), shared by the
 * sky that shows it and the world that suffers it: the sun's last three days as a red giant, its collapse at their
 * end, the front setting out once the globules are thrown, and the front arriving.
 */
object SupernovaTimeline {
    const val RED_GIANT_SECONDS = 3600f
    const val COLLAPSE_SECONDS = 7f
    const val FRONT_SETS_OUT_SECONDS = 1.5f
    const val FRONT_ARRIVES_SECONDS = 60f

    /** How far the front has come at [seconds], `0..1`: it sets out once the globules are thrown. */
    fun comeAt(seconds: Float): Float =
        ((seconds - FRONT_SETS_OUT_SECONDS) / (FRONT_ARRIVES_SECONDS - FRONT_SETS_OUT_SECONDS)).coerceIn(0f, 1f)

    /** How far the sun has swollen toward a red giant at [seconds], `0..1`, faster toward the end, before it collapses. */
    fun swollenAt(seconds: Float): Float {
        val swelling = ((seconds + RED_GIANT_SECONDS) / (RED_GIANT_SECONDS - COLLAPSE_SECONDS)).coerceIn(0f, 1f)
        return swelling * swelling
    }

    /** How far through its collapse the sun is at [seconds], `0..1`. */
    fun collapsedAt(seconds: Float): Float = ((seconds + COLLAPSE_SECONDS) / COLLAPSE_SECONDS).coerceIn(0f, 1f)
}

/**
 * The supernovas shown by hand on this server (`/age supernova`), by level, and what they do to the world while they
 * are shown: sunlight collectors dimming with the red giant and then gathering more and more as the front comes, and
 * what will burn catching fire as it arrives, as in an inferno. Only ever set by hand, and lost with the server.
 */
object SupernovaTrials {
    private val shown = mutableMapOf<Identifier, SupernovaTrial>()

    fun trialIn(level: ServerLevel): SupernovaTrial? = shown[level.dimension().identifier()]

    fun show(level: ServerLevel, trial: SupernovaTrial) {
        shown[level.dimension().identifier()] = trial
    }

    fun takeAway(level: ServerLevel): SupernovaTrial? = shown.remove(level.dimension().identifier())

    fun serverStopped() = shown.clear()

    private fun secondsIn(level: ServerLevel): Float? = trialIn(level)?.secondsAt(level.gameTime.toDouble())

    /**
     * How many times its ordinary sunlight a collector in [level] gathers: less and less as the sun swells into a red
     * giant, none by the end of its collapse, then all of it again at the explosion, climbing steadily to the strongest a
     * beam shows as the front arrives, so whoever is there can watch their beams burn.
     */
    fun sunlightIn(level: Level): Double {
        val seconds = (level as? ServerLevel)?.let(::secondsIn) ?: return ORDINARY
        return when {
            seconds < -SupernovaTimeline.RED_GIANT_SECONDS -> ORDINARY
            seconds < -SupernovaTimeline.COLLAPSE_SECONDS -> lerp(ORDINARY, GIANT_SUNLIGHT, SupernovaTimeline.swollenAt(seconds).toDouble())
            seconds < 0f -> lerp(GIANT_SUNLIGHT, 0.0, SupernovaTimeline.collapsedAt(seconds).toDouble())
            else -> lerp(ORDINARY, BRIGHTEST, (seconds / SupernovaTimeline.FRONT_ARRIVES_SECONDS).coerceAtMost(1f).toDouble())
        }
    }

    /** Each tick: what will burn under the sky catching fire through the last of the front's approach, in every level showing one. */
    fun tick(server: MinecraftServer) {
        for (level in server.allLevels) {
            val seconds = secondsIn(level) ?: continue
            val burning = burningAt(seconds)
            if (burning > 0.0) Inferno.burnUnder(level, BURNS_AS_THICKLY, burning, BURN_DAMAGE)
        }
    }

    /** How hard the coming front burns at [seconds], `0..1`: from the last [BURNS_FOR] of its approach, held until it ends everything. */
    private fun burningAt(seconds: Float): Double {
        val isOver = seconds > SupernovaTimeline.FRONT_ARRIVES_SECONDS + BURNS_PAST_CONTACT_SECONDS
        if (isOver) return 0.0
        val come = SupernovaTimeline.comeAt(seconds)
        return ((come - (1f - BURNS_FOR)) / BURNS_FOR).coerceIn(0f, 1f).toDouble()
    }

    private fun lerp(from: Double, to: Double, amount: Double) = from + (to - from) * amount

    private const val ORDINARY = 1.0

    /** What share of its ordinary sunlight a collector gathers from a full red giant, just before it collapses. */
    private const val GIANT_SUNLIGHT = 0.35

    /**
     * The most a collector gathers, as the front arrives: the strongest a beam shows, so the glow climbs visibly the
     * whole way in rather than topping out at once.
     */
    private const val BRIGHTEST = BeamSegment.MOST_STRENGTH_SHOWN.toDouble()

    /** The last share of the front's approach through which what will burn catches fire, and how long past contact. */
    private const val BURNS_FOR = 0.2f
    private const val BURNS_PAST_CONTACT_SECONDS = 7f

    /** How thickly the fires catch, and how hard what stands in the open burns, as an inferno's strongest. */
    private const val BURNS_AS_THICKLY = 1.0
    private const val BURN_DAMAGE = 1.0
}
