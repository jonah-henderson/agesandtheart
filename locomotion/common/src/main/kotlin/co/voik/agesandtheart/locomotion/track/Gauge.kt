package co.voik.agesandtheart.locomotion.track

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.util.StringRepresentable
import net.minecraft.world.phys.Vec3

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

/** Which side of its track a car's connectors hold it: hung beneath, or standing on it. */
enum class Hold(private val key: String) : StringRepresentable {
    HANGING("hanging"),
    STANDING("standing"),
    ;

    override fun getSerializedName(): String = key

    companion object {
        val CODEC: Codec<Hold> = StringRepresentable.fromEnum { Hold.entries.toTypedArray() }
    }
}

/** How a car is mounted on its track: the gauge it is built for, and how its connectors hold it. */
data class Mounting(val gauge: Gauge, val hold: Hold) {

    /** Only a car hung from a single rail is free to swing out on a bend; two rails, or a rail beneath, hold it steady. */
    val swings: Boolean get() = gauge == Gauge.ONE_RAIL && hold == Hold.HANGING

    /** Where a car's floor is from its track, in the car's own space. */
    val floor: Vec3 get() = when (hold) {
        Hold.HANGING -> Vec3(0.0, -HUNG_FLOOR_DROP, 0.0)
        Hold.STANDING -> Vec3(0.0, STANDING_FLOOR_RISE, 0.0)
    }

    /** What it is called in a command: `standard_hanging`, `one_rail_standing`. */
    val key: String get() = "${gauge.serializedName}_${hold.serializedName}"

    companion object {
        const val HUNG_FLOOR_DROP = 3.25
        const val STANDING_FLOOR_RISE = 0.7

        val ALL: List<Mounting> = Gauge.entries.flatMap { gauge -> Hold.entries.map { hold -> Mounting(gauge, hold) } }

        val CODEC: Codec<Mounting> = RecordCodecBuilder.create { instance ->
            instance.group(
                Gauge.CODEC.fieldOf("gauge").forGetter(Mounting::gauge),
                Hold.CODEC.fieldOf("hold").forGetter(Mounting::hold),
            ).apply(instance, ::Mounting)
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
