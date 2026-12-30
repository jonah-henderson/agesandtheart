package co.voik.agesandtheart.age.phenomena

import co.voik.agesandtheart.age.Manifestation
import co.voik.agesandtheart.age.Spending

/**
 * How far an Age's instability reached into each of a meteor storm's dials, each from nothing to all of it
 * (design §5.2). Read off the [Spending] rather than passed as one fury, so each dial moves only what it
 * names: [often] how often a storm gathers, [long] how long it lasts, [power] how hard its bodies land. And
 * [pace], how fast the book wrote them to fall, as a multiple of their own; [colour], what it wrote them to
 * burn in, null for their own violet; [cyclePeriod], how many ticks a turn of their colours takes where they turn;
 * and [size], how big it wrote them, from -1 to 1.
 */
data class MeteorDials(
    val often: Double,
    val long: Double,
    val power: Double,
    val pace: Double = OWN_PACE,
    val colour: String? = null,
    val cyclePeriod: Int? = null,
    val size: Double = UNSAID,
) {
    companion object {
        /** What an Age that bought nothing inflicts — a written storm as written. */
        val NONE = MeteorDials(often = 0.0, long = 0.0, power = 0.0)

        fun of(
            spending: Spending,
            written: Double = UNSAID,
            pace: Double = OWN_PACE,
            colour: String? = null,
            cyclePeriod: Int? = null,
            size: Double = UNSAID,
        ) = MeteorDials(
            often = spending.reach(Manifestation.METEORS, Manifestation.STORMS_OFTEN),
            long = spending.reach(Manifestation.METEORS, Manifestation.STORMS_LONG),
            power = harderBy(spending.reach(Manifestation.METEORS, Manifestation.STORMS_POWER), written),
            pace = pace,
            colour = colour,
            cyclePeriod = cyclePeriod,
            size = size,
        )
    }
}

/**
 * The same for a cave-in: [size] is how much ground one takes, [speed] how fast it goes once the warning
 * is over. Neither touches the warning itself.
 */
data class TectonicsDials(val size: Double, val speed: Double) {
    companion object {
        val NONE = TectonicsDials(size = 0.0, speed = 0.0)

        fun of(spending: Spending, written: Double = UNSAID) = TectonicsDials(
            size = harderBy(spending.reach(Manifestation.TECTONICS, Manifestation.CAVE_IN_SIZE), written),
            speed = harderBy(spending.reach(Manifestation.TECTONICS, Manifestation.CAVE_IN_SPEED), written),
        )
    }
}

/**
 * A sandfall's: [often] how often a column comes and how many may stand at once, [long] how long one
 * lives, [size] how wide it grows, [depth] how deep a pass buries, [scour] how hard it wears away what it crosses;
 * and [pace], how fast the book wrote a column to wander, as a multiple of its own.
 *
 * **Each axis has its own words** (Jonah, 2026-11-12): a size word its width, counting in full as a tornado's does
 * (`colossal sandfall` the widest there is); `swift` and `slow` how fast it buries as well as how fast it walks; and
 * `strong` and `weak` its scour. So a great burying column can leave the rock alone, and a narrow one scour it bare.
 */
data class SandfallDials(
    val often: Double,
    val long: Double,
    val size: Double,
    val depth: Double,
    val pace: Double = OWN_PACE,
    val scour: Double = 0.0,
) {
    companion object {
        val NONE = SandfallDials(often = 0.0, long = 0.0, size = 0.0, depth = 0.0)

        fun of(spending: Spending, befalling: Befalling = Befalling.ORDINARY) = SandfallDials(
            often = spending.reach(Manifestation.SANDFALL, Manifestation.COLUMNS_OFTEN),
            long = spending.reach(Manifestation.SANDFALL, Manifestation.COLUMNS_LONG),
            size = (spending.reach(Manifestation.SANDFALL, Manifestation.COLUMNS_SIZE) + befalling.size)
                .coerceIn(GENTLEST_REACH, WHOLE_REACH),
            depth = harderBy(spending.reach(Manifestation.SANDFALL, Manifestation.COLUMNS_DEPTH), befalling.writtenPace),
            pace = befalling.pace,
            scour = harderBy(spending.reach(Manifestation.SANDFALL, Manifestation.COLUMNS_SCOUR), befalling.strength),
        )
    }
}

/**
 * A tornado's: [often] how often one comes and how many may stand at once, [size] how wide and strong each is.
 *
 * **What the book wrote counts in full toward its size**, where every other harsh dial takes half of it
 * ([harderBy]): a `colossal tornado` is the widest there is (Jonah), and a `small` one the narrowest.
 */
data class TornadoDials(val often: Double, val size: Double, val pace: Double = OWN_PACE) {
    companion object {
        val NONE = TornadoDials(often = 0.0, size = 0.0)

        fun of(spending: Spending, written: Double = UNSAID, pace: Double = OWN_PACE) = TornadoDials(
            often = spending.reach(Manifestation.TORNADO, Manifestation.TWISTERS_OFTEN),
            size = (spending.reach(Manifestation.TORNADO, Manifestation.TWISTERS_SIZE) + written)
                .coerceIn(GENTLEST_REACH, WHOLE_REACH),
            pace = pace,
        )
    }
}

/**
 * A steam burst's: [often] how often one opens, [heat] how hard it scalds, [long] how long it blows, and [size] how far
 * it reaches. A size word counts in full, as a tornado's does.
 */
data class SteamDials(val often: Double, val heat: Double, val long: Double, val size: Double) {

    /** How far a jet reaches, in blocks: four, eight at the furthest and three for a small one. */
    val reach: Double
        get() = ORDINARY_REACH + size * (if (size < 0.0) SMALLER_BY else SteamBursts.MOST_REACH - ORDINARY_REACH)

    /** How long a jet blows, in seconds, before the draw moves it a little. */
    val seconds: Double get() = ORDINARY_SECONDS + long * (SteamBursts.MOST_SECONDS - ORDINARY_SECONDS)

    companion object {
        fun of(spending: Spending, befalling: Befalling = Befalling.ORDINARY) = SteamDials(
            often = spending.reach(Manifestation.STEAMBURST, Manifestation.BURSTS_OFTEN),
            heat = harderBy(spending.reach(Manifestation.STEAMBURST, Manifestation.BURSTS_HEAT), befalling.strength),
            long = spending.reach(Manifestation.STEAMBURST, Manifestation.BURSTS_LONG),
            size = (spending.reach(Manifestation.STEAMBURST, Manifestation.BURSTS_SIZE) + befalling.size)
                .coerceIn(GENTLEST_REACH, WHOLE_REACH),
        )

        private const val ORDINARY_REACH = 4.0
        private const val SMALLER_BY = 2.0
        private const val ORDINARY_SECONDS = 4.0
    }
}

/**
 * A blizzard's: [often] how often a storm comes, [long] how long each lasts, [visibility] how close the
 * whiteout closes in and how hard the snow drifts, [frostbite] how fast the cold gets into you.
 */
data class BlizzardDials(val often: Double, val long: Double, val visibility: Double, val frostbite: Double) {
    companion object {
        val NONE = BlizzardDials(often = 0.0, long = 0.0, visibility = 0.0, frostbite = 0.0)

        fun of(spending: Spending, written: Double = UNSAID) = BlizzardDials(
            often = spending.reach(Manifestation.BLIZZARD, Manifestation.SNOWSTORMS_OFTEN),
            long = spending.reach(Manifestation.BLIZZARD, Manifestation.SNOWSTORMS_LONG),
            visibility = harderBy(spending.reach(Manifestation.BLIZZARD, Manifestation.SNOWSTORMS_VISIBILITY), written),
            frostbite = harderBy(spending.reach(Manifestation.BLIZZARD, Manifestation.SNOWSTORMS_FROSTBITE), written),
        )
    }
}

/** A tempest's: [often] how often bolts come, [blast] how big a crater one digs, [fire] how much it sets alight. */
data class TempestDials(val often: Double, val blast: Double, val fire: Double) {
    companion object {
        val NONE = TempestDials(often = 0.0, blast = 0.0, fire = 0.0)

        fun of(spending: Spending, written: Double = UNSAID) = TempestDials(
            often = spending.reach(Manifestation.TEMPEST, Manifestation.BOLTS_OFTEN),
            blast = harderBy(spending.reach(Manifestation.TEMPEST, Manifestation.BOLTS_BLAST), written),
            fire = harderBy(spending.reach(Manifestation.TEMPEST, Manifestation.BOLTS_FIRE), written),
        )
    }
}

/**
 * An inferno's: [burnDamage] how much it hurts to stand out under open light, [lightIntensity] how dim that
 * light may get before the burning stops.
 */
data class InfernoDials(val burnDamage: Double, val lightIntensity: Double) {
    companion object {
        val NONE = InfernoDials(burnDamage = 0.0, lightIntensity = 0.0)

        fun of(spending: Spending, written: Double = UNSAID) = InfernoDials(
            burnDamage = harderBy(spending.reach(Manifestation.INFERNO, Manifestation.BURN_DAMAGE), written),
            lightIntensity = harderBy(spending.reach(Manifestation.INFERNO, Manifestation.LIGHT_INTENSITY), written),
        )
    }
}

/** A fog's: [often] how much of the time a bank lies over the Age, [thickness] how close one closes in. */
data class FogDials(val often: Double, val thickness: Double) {
    companion object {
        val NONE = FogDials(often = 0.0, thickness = 0.0)

        fun of(spending: Spending, written: Double = UNSAID) = FogDials(
            often = spending.reach(Manifestation.FOG, Manifestation.BANKS_OFTEN),
            thickness = harderBy(spending.reach(Manifestation.FOG, Manifestation.BANKS_THICKNESS), written),
        )
    }
}

/**
 * A gale's: [often] how much of the time one blows, [push] how hard it leans, [gusts] how often it gusts, [force]
 * how hard a gust shoves, and [sudden] how little warning one gives.
 */
data class GaleDials(val often: Double, val push: Double, val gusts: Double, val force: Double, val sudden: Double) {
    companion object {
        val NONE = GaleDials(often = 0.0, push = 0.0, gusts = 0.0, force = 0.0, sudden = 0.0)

        /**
         * Every gale gusts, one nothing bought for at the mild end: now and then, at the gentlest, with the most
         * warning. Instability buys more of each, and a book writing it fiercer or gentler moves how hard.
         */
        fun of(spending: Spending, written: Double = UNSAID) = GaleDials(
            often = spending.reach(Manifestation.GALE, Manifestation.WINDS_OFTEN),
            push = harderBy(spending.reach(Manifestation.GALE, Manifestation.WINDS_PUSH), written),
            gusts = maxOf(LEAST_GUSTS, spending.reach(Manifestation.GALE, Manifestation.GUSTS_OFTEN)),
            force = harderBy(spending.reach(Manifestation.GALE, Manifestation.GUSTS_FORCE), written),
            sudden = spending.reach(Manifestation.GALE, Manifestation.GUSTS_SUDDEN),
        )

        /** How often a gale gusts with nothing bought: about once in a minute and a half. */
        private const val LEAST_GUSTS = 0.2
    }
}

/**
 * A harsh dial with how hard the book wrote the phenomenon laid on it: [written] from -1 to 1 moves it up to
 * half way on toward its fury, or as far below ordinary — a reach under nought is a gentler one than an Age
 * that bought nothing has, which every reader of a harsh dial takes.
 */
internal fun harderBy(reach: Double, written: Double): Double =
    (reach + written * WRITTEN_SHARE_OF_A_DIAL).coerceIn(GENTLEST_REACH, WHOLE_REACH)

private const val WRITTEN_SHARE_OF_A_DIAL = 0.5
private const val GENTLEST_REACH = -0.5
private const val WHOLE_REACH = 1.0

/** What a dial carries where the book said nothing of how hard. */
private const val UNSAID = 0.0

/** And of how fast. */
private const val OWN_PACE = 1.0

/**
 * **What a dial bought in full is worth: what `teeming` is to a written claim.** One figure for every dial
 * that scales a rate, so an Age that has spent everything on how often storms come has storms as often as
 * a book asking for teeming ones, and the two compound where both are true.
 */
internal fun asIfTeeming(density: Double, reach: Double): Double = density * (1.0 + reach * (TEEMING - 1.0))

/** `teeming`'s amount — `art/grammar/teeming.json`'s rung. */
private const val TEEMING = 4.0
