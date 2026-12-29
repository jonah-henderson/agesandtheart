package co.voik.agesandtheart.age.phenomena

import co.voik.agesandtheart.age.AgeComposition
import co.voik.agesandtheart.age.Spending
import co.voik.agesandtheart.age.aspect.Phenomenon
import co.voik.agesandtheart.age.aspect.PlanetaryRingsAspect
import co.voik.agesandtheart.age.consequence.StrangeGravity
import co.voik.ephemeris.sky.PlanetaryRings
import co.voik.agesandtheart.age.aspect.Recurrence
import co.voik.agesandtheart.age.aspect.Rung
import co.voik.agesandtheart.content.Lures
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.player.Player
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.RandomSource
import net.minecraft.world.level.entity.EntityTypeTest
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.phys.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * An Age that the sky falls on, in strays and in showers (design §5.2).
 *
 * **Strays fall all the time**, one body at a time somewhere in sight, most of them small and a few far larger than
 * a storm's; **storms come now and then**, as many bodies as their length allows. Each is a [MeteorStorm] entity, a
 * stray being one of a single body that casts no violet.
 *
 * **The phenomenon is the storm ([MeteorStorm]); this is only the weather that gathers them.** Everything
 * that happens once one is up happens on the entity, which is what lets this stay a couple of rolls a tick
 * however long a storm runs — the same division `Sandfall` makes, and for the same reason.
 *
 * **Three dials** ([MeteorDials]): how *often* a storm gathers, how *long* it lasts, and how *hard* the
 * bodies come in. Instability buys each apart; a written rung raises the first two, and where both are
 * true they compound. How many bodies a storm drops follows how long it lasts and nothing else, since
 * every body is a light drawn in the sky.
 */
object Meteors {

    /**
     * One tick of it: whether another storm gathers, and where.
     *
     * **At most one at a time under an ordinary claim.** A shower is an event you notice and answer, and
     * two at once over the same country would read as weather rather than as an arrival — so the count is
     * what a rung raises first.
     */
    fun fall(level: ServerLevel, recurrence: Recurrence, dials: MeteorDials, rings: PlanetaryRings?) {
        if (Sampling.watchers(level).isEmpty()) return
        shedAStray(level, recurrence.often, dials, rings)
        // **Rolled at the quickened rate, and thinned back out again when nothing drew it.** A lure
        // shortens the wait, but asking whether one exists is a scan — so doing it on every tick to
        // decide whether to roll would cost a thousand times what it saves. Rolling at the faster rate
        // and letting three in four through without a lure comes to the same two rates and asks the
        // question about three times an hour instead.
        // A constant shower gathers its next storm as soon as the last is spent, asked on a slow beat.
        val owed = PhenomenaCeiling.isOwed(level, Phenomenon.METEORS) ||
            (recurrence.isConstant && level.random.nextInt(CONSTANT_BEAT) == NOW)
        if (!owed && level.random.nextInt(quickenedFor(asIfTeeming(recurrence.often, dials.often))) != NOW) return
        // **Counted after the roll, not before it.** This walks the level's whole entity list, and asking
        // it on every tick of every meteoric Age is thousands of class checks twenty times a second for an
        // answer that is nearly always the same. Behind the roll it is asked about three times an hour,
        // which is the same argument the comment above makes about the lure.
        if (gatheringIn(level) >= MOST_AT_ONCE) return
        val somebody = Sampling.somebody(level) ?: return
        val drawn = drawnNear(level, somebody.position())
        if (!owed && drawn == null && level.random.nextDouble() > WITHOUT_A_LURE) return
        if (!PhenomenaCeiling.mayBegin(level, Phenomenon.METEORS)) return
        // How often is also how long: a frequent shower spends more of the time falling, each storm longer.
        gatherOneNearSomebody(level, somebody, drawn, recurrence.often, dials)
    }

    /**
     * Whether an Age's rings come down on it: rings overhead, and a pull heavier than vanilla's, written or
     * inflicted — a world pulling its own rings down (design §7.1.2). Meteors befall such an Age with no word for
     * them written.
     */
    fun shedByItsRings(composition: AgeComposition, seed: Long, spending: Spending): Boolean {
        val hasRings = PlanetaryRingsAspect.ringsIn(composition, seed) != null
        return hasRings && StrangeGravity.pullIn(composition, seed, spending) > VANILLAS_PULL
    }

    /**
     * Now and then, one body falling on its own somewhere in sight of somebody: **about once a minute** in an ordinary
     * meteoric Age, more often the more often its book wrote meteors and the more solid its rings.
     */
    private fun shedAStray(level: ServerLevel, often: Double, dials: MeteorDials, rings: PlanetaryRings?) {
        if (level.random.nextInt(betweenStraysFor(often, rings)) != NOW) return
        val somebody = Sampling.somebody(level) ?: return
        val random = level.random
        val bearing = random.nextDouble() * FULL_TURN
        val away = roomFor(level) * (STRAY_NEAREST_SHARE + random.nextDouble() * (STRAY_FURTHEST_SHARE - STRAY_NEAREST_SHARE))
        val spot = BlockPos.containing(somebody.x + cos(bearing) * away, somebody.y, somebody.z + sin(bearing) * away)
        dropAStray(level, spot, dials, straySize(random, rings, dials.size))
    }

    /**
     * **The one place a stray is stood up**, as [raise] is for a storm: one body of [size], aimed at [spot], breaking
     * away from the Age's rings where it came of them.
     */
    fun dropAStray(level: ServerLevel, spot: BlockPos, dials: MeteorDials, size: Float): MeteorStorm {
        val where = Vec3(spot.x + HALF, standsAbove(level, spot, STRAY_REACH), spot.z + HALF)
        return MeteorStorm.gatherAt(
            level, where, bodies = ONE, falling = ONE, fury = dials.power, reach = STRAY_REACH, pace = dials.pace,
            colour = dials.colour, cyclePeriod = dials.cyclePeriod, isStray = true, size = size,
            breakAway = breakAwayIn(level),
        )
    }

    /**
     * Where on the Age's rings a body breaks away from, drawn afresh; null where it has none, or its meteors were written
     * everywhere.
     */
    private fun breakAwayIn(level: ServerLevel): RingBreakAway? =
        Happenings.ringsSheddingIn(level)?.let { RingShedding.breakAwayFrom(it, level.random) }

    /** How long to wait between strays, in ticks of rolling. */
    private fun betweenStraysFor(often: Double, rings: PlanetaryRings?): Int {
        val solidity = rings?.let(PlanetaryRingsAspect::solidityOf) ?: ORDINARY_SHARE
        val ringsShed = SPARSEST_SHEDS + (SOLIDEST_SHEDS - SPARSEST_SHEDS) * solidity
        val written = (often / Rung.ORDINARY).coerceAtLeast(A_TRICKLE)
        return (BETWEEN_STRAYS / (written * ringsShed)).roundToInt().coerceAtLeast(ONE)
    }

    /**
     * How big a stray is against a storm's body: **mostly small, and now and then far larger**, a long tail drawn
     * thinner where the rings are a thin ribbon and fatter where they are a broad band. What the book [written] of their
     * size moves both ends of it.
     */
    private fun straySize(random: RandomSource, rings: PlanetaryRings?, written: Double): Float {
        val breadth = rings?.let(PlanetaryRingsAspect::breadthOf) ?: ORDINARY_SHARE
        val skew = THINNEST_RINGS_SKEW + (BROADEST_RINGS_SKEW - THINNEST_RINGS_SKEW) * breadth
        val sizes = straySizes(written)
        return (sizes.start + (sizes.endInclusive - sizes.start) * random.nextDouble().pow(skew)).toFloat()
    }

    /** The smallest and largest a stray may be where the book wrote a size of [written], from -1 to 1. */
    fun straySizes(written: Double): ClosedFloatingPointRange<Double> =
        if (written >= 0.0) {
            SMALLEST_STRAY * COLOSSAL_SMALLEST_TIMES.pow(written)..LARGEST_STRAY + (LARGEST_COLOSSAL_STRAY - LARGEST_STRAY) * written
        } else {
            SMALLEST_STRAY.toDouble()..LARGEST_STRAY * MINUSCULE_LARGEST_TIMES.pow(-written)
        }

    /** How big a storm's bodies are where the book wrote a size of [written], from -1 to 1. */
    fun stormSize(written: Double): Float {
        val times = if (written >= 0.0) COLOSSAL_STORM_TIMES.pow(written) else MINUSCULE_STORM_TIMES.pow(-written)
        return (MeteorStorm.A_STORMS_SIZE * times).toFloat()
    }

    /**
     * The plane a storm hangs its bodies off: **the highest ground under the disc, not the ground under
     * its middle** (Jonah, 2026-09-07).
     *
     * A body is thrown from a point up its own entry line measured off this plane, and aimed at the ground
     * where it lands. Taking the plane from the middle alone is right on a hillside and wrong on anything
     * steep: over an Age whose land reaches the ceiling, a shallow arrival starts twenty-odd blocks above
     * the *centre's* ground and therefore well inside a mountain a hundred blocks away. Sampling the disc
     * and taking the highest costs a handful of heightmap lookups three times an hour, and on flat ground
     * it is exactly what the old rule gave.
     *
     * **It is not a guarantee.** A spire between the samples can still poke above the plane, and a body
     * aimed past it will meet it — which is a meteor hitting a mountain, and reads as one. What this rules
     * out is the systematic case: an entire storm starting underground.
     */
    fun standsAbove(level: ServerLevel, middle: BlockPos, reach: Double): Double {
        var highest = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, middle).y
        val step = (reach * TWICE / ACROSS_THE_DISC).roundToInt().coerceAtLeast(ONE)
        var awayX = -reach.roundToInt()
        while (awayX <= reach) {
            var awayZ = -reach.roundToInt()
            while (awayZ <= reach) {
                val at = middle.offset(awayX, 0, awayZ)
                val ground = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, at).y
                if (ground > highest) highest = ground
                awayZ += step
            }
            awayX += step
        }
        return highest.toDouble()
    }

    /**
     * How many are already up — **and still ticking**.
     *
     * A storm left behind in a chunk that stops ticking entities stands there frozen, unfinished, for as
     * long as the chunk stays loaded, and counted here it held off every storm after it. It finishes when
     * somebody goes back, catching up on what it owes.
     *
     * **A walk of every entity in the level**, not of the storms — `EntityTypeTest` filters the result and
     * does not index it. Bounded by [MOST_AT_ONCE] in what it *returns*, which is not the same as what it
     * costs, so it is asked behind the roll rather than in front of it.
     */
    private fun gatheringIn(level: ServerLevel): Int =
        level.getEntities(EntityTypeTest.forClass(MeteorStorm::class.java)) { storm ->
            !storm.isStray && level.isPositionEntityTicking(storm.blockPosition())
        }.size

    /**
     * How far from a watcher a storm may do anything at all, in blocks.
     *
     * **Everything a storm involves has to happen inside this, and that is what bounds the disc.** Past a
     * player's chunks, a body is thrown into ground neither side can read and into a chunk that does not
     * tick: it never falls, and the light that promised it goes out over nothing (Jonah, walked). Vanilla
     * fixes both limits and neither can be bought off — entities tick only within the simulation distance,
     * and one is drawn to a client only within `min(its tracking range, that player's view distance)`.
     *
     * A chunk of margin, because a player walks while a storm is coming in.
     */
    fun withinSight(level: ServerLevel): Double {
        val players = level.server.playerList
        val chunks = minOf(players.viewDistance, players.simulationDistance) - A_CHUNK_OF_MARGIN
        return (chunks * CHUNK_WIDTH).toDouble().coerceAtLeast(CHUNK_WIDTH.toDouble())
    }

    /**
     * And what is left for the disc once a body's own entry line has taken its share.
     *
     * A body is thrown from [MeteorStorm.ENTRY_RANGE] back up its line, so the throw is that much further
     * out than the place it is aimed at — which is the part of this that is spent before anything is
     * placed. What remains is the storm's distance from the watcher plus its reach, together.
     */
    private fun roomFor(level: ServerLevel): Double =
        (withinSight(level) - MeteorStorm.ENTRY_RANGE).coerceAtLeast(SMALLEST_REACH)

    /**
     * How far out a storm gathers from the watcher it gathers near, in blocks.
     *
     * Public because the debug trigger stands one at this distance when it is not told another: a storm
     * somebody asked for should be the storm the Age would have raised, and a figure of its own would drift
     * from this one the moment a view distance changed.
     */
    fun gathersAway(level: ServerLevel): Double = roomFor(level) * ((NEAREST_SHARE + FURTHEST_SHARE) / TWICE)

    /**
     * Gathers one out past somebody, **on the ground it will fall on**.
     *
     * A storm is a place rather than a thing in the air, and where that place *is* has to include its
     * height: a body is thrown from where its own light hung and aimed at the ground, so every block a
     * storm hangs above that ground steepens the arrival past the angle it was drawn at. Hanging one
     * forty-five up turned a ten-degree approach into twenty-six, and the sky and the rock stopped
     * agreeing about how a meteor comes in (Jonah, walked). Sitting it on the surface costs nothing —
     * nothing collides with it, nothing draws it, and the lights it hangs are thousands of blocks up.
     *
     * **Out past, never on top of.** A storm centred on a player is a scripted event rather than weather,
     * and design §5.2 refuses it in as many words: falling *near you* rather than *at you* is what leaves
     * shelter and running worth anything.
     *
     * **What the budget took is the storm watched from outside it.** The offset is a share of the room a
     * client leaves ([roomFor]) rather than a distance of its own, and at an ordinary view distance that
     * offset is smaller than the reach — so a player is inside the disc rather than beside it, and running
     * out of it is the whole of the answer. Design §5.2 is written as though standing outside one were the
     * common case; it is now the case only at a wide view distance.
     */
    private fun gatherOneNearSomebody(
        level: ServerLevel,
        somebody: Player,
        drawn: Lures.Drawn?,
        often: Double,
        dials: MeteorDials,
    ) {
        val random = level.random
        val bearing = random.nextDouble() * FULL_TURN
        val room = roomFor(level)
        val away = room * (NEAREST_SHARE + random.nextDouble() * (FURTHEST_SHARE - NEAREST_SHARE))
        val spot = BlockPos.containing(somebody.x + cos(bearing) * away, somebody.y, somebody.z + sin(bearing) * away)
        raise(level, spot, often, dials, drawn)
    }

    /**
     * **The one place a storm is stood up**, whoever asked for it.
     *
     * Everything about where it falls and how it behaves is decided here — the lure, the plane it hangs
     * off, how long it lasts and how many bodies that comes to — because the debug command has now twice
     * drifted from written weather by working any of it out for itself. Once over the ground it hangs off,
     * and once over lures, which it simply never consulted (Jonah, walked both). A caller supplies where
     * it would otherwise fall and what the Age is like; anything it passes beyond that is an override.
     *
     * [otherwise] is where it goes with nothing drawing it; [drawn] wins when there is.
     */
    fun raise(
        level: ServerLevel,
        otherwise: BlockPos,
        often: Double,
        dials: MeteorDials,
        drawn: Lures.Drawn?,
        slant: Double? = null,
        lasting: Int? = null,
    ): MeteorStorm {
        val middle = if (drawn != null) {
            BlockPos.containing(drawn.at.x, otherwise.y.toDouble(), drawn.at.z)
        } else {
            otherwise
        }
        val asked = drawn?.let { Lures.reachFor(it.blocks) } ?: MeteorStorm.REACH
        val reach = asked.coerceAtMost(roomLeftAround(level, middle))
        val where = Vec3(middle.x + HALF, standsAbove(level, middle, reach), middle.z + HALF)
        val falling = lasting ?: lengthenedBy(
            MeteorStorm.SHORTEST_FALL +
                level.random.nextInt(MeteorStorm.ORDINARY_FALL - MeteorStorm.SHORTEST_FALL + ONE),
            asIfTeeming(often, dials.long),
        )
        // An angle somebody named is theirs to look at, so it is not the rings'.
        val breakAway = if (slant == null) breakAwayIn(level) else null
        val storm = MeteorStorm.gatherAt(
            level, where, bodiesFor(falling), falling, dials.power, slant, reach, dials.pace, dials.colour, dials.cyclePeriod,
            size = stormSize(dials.size),
            breakAway = breakAway,
        )
        PhenomenaCeiling.began(level, Phenomenon.METEORS, storm)
        return storm
    }

    /**
     * How wide a storm centred at [middle] may spread, given where the nearest watcher is standing.
     *
     * The disc and the distance out to it come out of one budget, so a storm that gathered further off is
     * a tighter one rather than one whose far side lands where nobody can see it. A storm the debug
     * command stood up beyond the budget altogether keeps the floor and says what it got.
     */
    private fun roomLeftAround(level: ServerLevel, middle: BlockPos): Double {
        val watching = Sampling.watchers(level).minByOrNull { awayFrom(it.position(), middle) }
            ?: return MeteorStorm.REACH
        return (roomFor(level) - awayFrom(watching.position(), middle)).coerceAtLeast(SMALLEST_REACH)
    }

    /** How far apart two places are on the ground, which is the distance every limit here is measured in. */
    private fun awayFrom(watcher: Vec3, middle: BlockPos): Double =
        hypot(watcher.x - (middle.x + HALF), watcher.z - (middle.z + HALF))

    /**
     * What is drawing a storm near here, if anything — the lure a caller must consult before [raise].
     *
     * **A lure reaches as far as a storm can**, rather than further: one found beyond that would draw a
     * storm to a place whose bodies could not be thrown, which is the lure doing the very thing this
     * phenomenon was just taught not to do.
     */
    fun drawnNear(level: ServerLevel, around: Vec3): Lures.Drawn? =
        Lures.nearest(level, around, roomFor(level))

    /**
     * How many bodies a storm drops over the whole of its life, which is also what the sky promises: **a
     * body every quarter-second, for as long as it falls**, and nothing else changes it (Jonah,
     * 2026-09-23). Every one is a light in the sky before it is a rock on the ground, so a longer storm is
     * more of them and a harder one is not.
     */
    private fun bodiesFor(falling: Int): Int = (falling / EVERY).coerceAtLeast(ONE)

    /**
     * A storm's own length — **ten seconds at the low end, a full minute at the high** (Jonah).
     *
     * A minute of bodies at full weight drills a landscape down rather than pocking it, which is what the
     * top of this scale is meant to be: not a longer nuisance but a different order of event.
     */
    private fun lengthenedBy(falling: Int, often: Double): Int =
        (falling * (ONE_WHOLE + (often - Rung.ORDINARY) * LONGER_WHEN_TEEMING))
            .roundToInt()
            .coerceIn(MeteorStorm.SHORTEST_FALL, MeteorStorm.LONGEST_FALL)

    /**
     * How long to wait between storms, in ticks of rolling.
     *
     * A quiet Age goes minutes between them; a teeming one is scarcely out of one. Divided rather than
     * subtracted so the ends of the range stay proportionate however the middle is tuned.
     */
    private fun betweenStormsFor(often: Double): Int =
        (BETWEEN_STORMS / (often / Rung.ORDINARY).coerceAtLeast(A_TRICKLE)).roundToInt().coerceAtLeast(ONE)

    /** The wait a lure would buy, which is what the roll is actually made at — see [fall]. */
    private fun quickenedFor(often: Double): Int =
        (betweenStormsFor(often) * WITH_A_LURE).roundToInt().coerceAtLeast(ONE)

    private const val NOW = 0
    private const val ONE = 1
    private const val ONE_WHOLE = 1.0

    /**
     * How much of [roomFor]'s budget goes on standing the storm away from the watcher, the rest being its
     * reach — **far enough out to be somewhere else, and never so far that its far side is out of sight**.
     *
     * Shares rather than distances, because the budget is the player's own view and simulation distances
     * and a storm has to fit whatever those are. At the usual twelve chunks this is a storm gathered
     * sixteen to forty blocks off with a reach of forty to sixty-four, where it used to be forty to a
     * hundred and fifty off with a reach of a hundred and thirty-five — smaller, and every body of it
     * lands where it can be watched landing.
     */
    private const val NEAREST_SHARE = 0.2
    private const val FURTHEST_SHARE = 0.5

    /** No storm is thinner than this, however little room a view distance leaves it. */
    private const val SMALLEST_REACH = 16.0

    /** Kept back from the view distance, because a player walks while a storm is coming in. */
    private const val A_CHUNK_OF_MARGIN = 1
    private const val CHUNK_WIDTH = 16

    /**
     * One storm at a time, whatever the rung. A rung already buys more storms by shortening the wait
     * between them, and two at once is every light in the sky drawn twice a frame.
     */
    private const val MOST_AT_ONCE = 1

    /** How often a constant shower asks whether its last storm is spent, in ticks: every five seconds. */
    private const val CONSTANT_BEAT = 100

    /** A body every this many ticks — four a second. */
    private const val EVERY = 5

    /** What the book's frequency adds to a storm's length: an ordinary Age ten seconds, a frequent one a minute. */
    private const val LONGER_WHEN_TEEMING = 1.0

    /**
     * How long an ordinary meteoric Age waits between storms, in ticks — **ten minutes** on average. The roll
     * and the lure's thinning in [fall] cancel, so this is the average.
     *
     * **The frequency divides this rather than multiplying a base nobody sees.** The old shape was
     * `3600 / (1 + density × 5)`, which put an *ordinary* claim at six times its own base rate and left
     * the written figure meaning nothing — thirty seconds between storms, which is a siege rather than
     * weather. The frequency says what it does: twice as frequent, twice as often.
     *
     * Rain is the scale this is pitched against: vanilla begins a downpour about every eighty minutes.
     * A storm being rarer than the material's own farm wants is deliberate — the crater deposit (§5.2)
     * is the trickle that makes the first astrite affordable, and the lure is what makes the rest of it.
     */
    private const val BETWEEN_STORMS = 12000.0

    /** No rung goes to nothing; a claim this faint still means the Age has meteors in it. */
    private const val A_TRICKLE = 0.1

    /** How many samples span the disc when looking for the highest ground under it. */
    private const val ACROSS_THE_DISC = 6
    private const val TWICE = 2.0
    private const val HALF = 0.5

    /** What a lure takes off the wait, and the share that must be thinned out again without one. */
    private const val WITH_A_LURE = 0.75
    private const val WITHOUT_A_LURE = 0.75

    private const val FULL_TURN = 2.0 * PI

    /** Vanilla's gravity, past which a ringed Age pulls its rings down. */
    private const val VANILLAS_PULL = 1.0

    /** How long an ordinary meteoric Age waits between strays, in ticks: a minute. */
    private const val BETWEEN_STRAYS = 1200.0

    /** How many times as often the sparsest and the solidest rings shed one, against ordinary rings. */
    private const val SPARSEST_SHEDS = 0.4
    private const val SOLIDEST_SHEDS = 2.0

    /** Where unsaid rings stand on a share, and where an Age with no rings is taken to. */
    private const val ORDINARY_SHARE = 0.5

    /** A stray's size against a storm's body where the book said nothing of it, at the least and the most. */
    const val SMALLEST_STRAY = 0.4f
    private const val LARGEST_STRAY = 3.0f

    /** The largest a `colossal` stray may be, how many times larger its smallest is, and what a `minuscule` one's largest keeps. */
    const val LARGEST_COLOSSAL_STRAY = 6.0f
    private const val COLOSSAL_SMALLEST_TIMES = 5.0
    private const val MINUSCULE_LARGEST_TIMES = 0.8 / 3.0

    /** How many times its own size a storm's body is at `colossal` and at `minuscule`. */
    private const val COLOSSAL_STORM_TIMES = 3.0
    private const val MINUSCULE_STORM_TIMES = 0.4

    /**
     * The power a draw is raised to for a stray's size: higher keeps more of them small. Ordinary rings put half of
     * them under about two thirds of a storm's body and one in a hundred near the largest.
     */
    private const val THINNEST_RINGS_SKEW = 5.0
    private const val BROADEST_RINGS_SKEW = 2.0

    /** How far out a stray falls, as shares of [roomFor]: somewhere in sight, and never on top of anybody. */
    private const val STRAY_NEAREST_SHARE = 0.1
    private const val STRAY_FURTHEST_SHARE = 0.9

    /** How wide a stray's one body may land from where it was aimed. */
    private const val STRAY_REACH = 3.0
}
