package co.voik.agesandtheart.locomotion.track

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.Direction
import net.minecraft.util.StringRepresentable
import java.util.Optional

/**
 * The rails a track has: one, or two at one of three gauges. Each rail is [across] to the right of the track's line, its
 * middle there, and [thickness] thick. Narrow keeps both within one block; standard leaves a clear block between them, and
 * wide two, each rail lying against the clear blocks' edges.
 */
enum class Gauge(private val key: String, val thickness: Double, val across: List<Double>) : StringRepresentable {
    ONE_RAIL("one_rail", MONORAIL_THICKNESS, listOf(0.0)),
    NARROW("narrow", RAIL_THICKNESS, besideAGap(NARROW_GAP)),
    STANDARD("standard", RAIL_THICKNESS, besideAGap(STANDARD_GAP)),
    WIDE("wide", RAIL_THICKNESS, besideAGap(WIDE_GAP)),
    ;

    override fun getSerializedName(): String = key

    val hasTwoRails: Boolean get() = across.size > 1

    /** How far apart the middles of its two rails are, or none for one rail. */
    val railsApart: Double get() = across.max() - across.min()

    /** Whether its gap is an even number of blocks, so that the track's line runs along a block's edge rather than its middle. */
    val runsAlongAnEdge: Boolean get() = this == WIDE

    companion object {
        val CODEC: Codec<Gauge> = StringRepresentable.fromEnum { Gauge.entries.toTypedArray() }
    }
}

private const val MONORAIL_THICKNESS = 0.3
private const val RAIL_THICKNESS = 0.14
private const val NARROW_GAP = 0.76
private const val STANDARD_GAP = 1.0
private const val WIDE_GAP = 2.0

private fun besideAGap(gap: Double): List<Double> {
    val middle = gap / 2 + RAIL_THICKNESS / 2
    return listOf(-middle, middle)
}

/** Which side of its track a car's bogeys hold it: hung beneath, standing on it, or beside track that runs up its side. */
enum class Hold(private val key: String) : StringRepresentable {
    HANGING("hanging"),
    STANDING("standing"),
    BESIDE("beside"),
    ;

    override fun getSerializedName(): String = key

    companion object {
        val CODEC: Codec<Hold> = StringRepresentable.fromEnum { Hold.entries.toTypedArray() }
    }
}

/**
 * How a car is mounted on its track: the gauge it is built for, and the way its wheels face its rails from the bogeys that
 * hold it, which stand in the track's own cells, in the car's own space ([Direction.NORTH] its front): down for a car standing
 * on them. Its track runs along its front and back where the rails are above or below it, and up its side where they are
 * beside it.
 */
data class Mounting(val gauge: Gauge, val rail: Direction) {

    constructor(gauge: Gauge, hold: Hold) : this(gauge, railOf(hold))

    val hold: Hold get() = when (rail) {
        Direction.UP -> Hold.HANGING
        Direction.DOWN -> Hold.STANDING
        Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST -> Hold.BESIDE
    }

    val isBeside: Boolean get() = hold == Hold.BESIDE

    /** The axis of the car's own space its track runs along. */
    val trackAxis: Direction.Axis get() = if (isBeside) Direction.Axis.Y else Direction.Axis.Z

    /** Only a car hung from a single rail is free to swing out on a bend; two rails, or a rail beneath or beside, hold it steady. */
    val swings: Boolean get() = gauge == Gauge.ONE_RAIL && hold == Hold.HANGING

    /** What it is called in a command: `standard_hanging`, `one_rail_standing`. */
    val key: String get() = "${gauge.serializedName}_${hold.serializedName}"

    companion object {
        /** Every mounting a car is laid on by a command: hanging or standing, at each gauge. */
        val ALL: List<Mounting> = Gauge.entries.flatMap { gauge -> listOf(Hold.HANGING, Hold.STANDING).map { hold -> Mounting(gauge, hold) } }

        private fun railOf(hold: Hold): Direction = when (hold) {
            Hold.HANGING -> Direction.UP
            Hold.STANDING -> Direction.DOWN
            Hold.BESIDE -> error("a car held beside its track says which side")
        }

        /** As saved: its gauge and the way its rail lies; or, saved before that, how it was held. */
        val CODEC: Codec<Mounting> = RecordCodecBuilder.create { instance ->
            instance.group(
                Gauge.CODEC.fieldOf("gauge").forGetter(Mounting::gauge),
                Direction.CODEC.optionalFieldOf("rail").forGetter { Optional.of(it.rail) },
                Hold.CODEC.optionalFieldOf("hold").forGetter { Optional.empty() },
            ).apply(instance) { gauge, rail, hold -> Mounting(gauge, rail.orElseGet { railOf(hold.orElse(Hold.HANGING)) }) }
        }

        /** As a line saved before gauges said it: `{rails, hold}`, one rail or two narrow. */
        val BEFORE_GAUGES: Codec<Mounting> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.STRING.fieldOf("rails").forGetter { if (it.gauge == Gauge.ONE_RAIL) "one" else "two" },
                Hold.CODEC.fieldOf("hold").forGetter(Mounting::hold),
            ).apply(instance) { rails, hold -> Mounting(if (rails == "one") Gauge.ONE_RAIL else Gauge.NARROW, hold) }
        }
    }
}
