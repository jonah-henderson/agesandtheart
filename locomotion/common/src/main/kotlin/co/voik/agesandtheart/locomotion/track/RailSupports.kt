package co.voik.agesandtheart.locomotion.track

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.util.StringRepresentable
import net.minecraft.world.level.block.Block
import net.minecraft.world.phys.Vec3
import java.util.Optional
import kotlin.math.abs
import kotlin.math.ceil

/** Which side of its rail a support closes round, standing [away] from the rail on that side: the bottom, from the cell beneath. */
enum class SupportGrip(private val key: String, val away: Direction) : StringRepresentable {
    BOTTOM("bottom", Direction.DOWN),
    TOP("top", Direction.UP),
    NORTH("north", Direction.NORTH),
    SOUTH("south", Direction.SOUTH),
    EAST("east", Direction.EAST),
    WEST("west", Direction.WEST),
    ;

    override fun getSerializedName(): String = key

    companion object {
        val CODEC: Codec<SupportGrip> = StringRepresentable.fromEnum { SupportGrip.entries.toTypedArray() }
    }
}

/** A support standing by the span between the anchors [spanned], closing round its rails' [grip] side, drawn in [look]'s texture where it has one. */
data class RailSupport(val spanned: Set<BlockPos>, val grip: SupportGrip, val look: Block? = null)

/** A cell a support can go in beside a span, the side of the rail it grips from there, and where it grips, [at] a point [along] the span. */
data class SupportPlace(val cell: BlockPos, val grip: SupportGrip, val at: Vec3, val along: Double)

/**
 * Where supports go along a span: in the cell beside each cell a rail passes through, on any side of it, gripping it where it
 * passes nearest that cell's middle, seen from the side it grips; never in a cell the track itself passes through. A
 * support under or over the way track lies grips both its rails, from the cell beside its line; one to the side of two rails
 * grips only the nearer.
 */
object RailSupports {
    private const val SAMPLED_EVERY = 1.0 / 16

    /** How nearly the way a support stands from its rail may be the way the rail runs, as a cosine. */
    private const val MOST_END_ON = 0.95

    /** How far from a support's cell the track it grips, and all that bears on whether it may stand there, may be. */
    private const val BEARS_ON_A_CELL = 4.0

    /**
     * What a support closes round: [rails], from the way [towardTheSupport], which is right, left, up or down of the track;
     * and the way [across] them from there.
     */
    class Held(val rails: List<RailSpot>, val towardTheSupport: Vec3, val across: Vec3) {
        val isTheNearerOfTwo: Boolean get() = rails.size == 1 && rails.single().across != 0.0
    }

    /** What a support gripping [grip] closes round of track at [gauge] lying as [frame]. */
    fun heldBy(grip: SupportGrip, gauge: Gauge, frame: TrackFrame): Held {
        val alongUp = frame.up.dot(grip.away.unitVec3)
        val alongRight = frame.right.dot(grip.away.unitVec3)
        val isUnderOrOver = gauge.isGravity || abs(alongUp) >= abs(alongRight)
        if (isUnderOrOver) {
            val rails = if (gauge.isGravity) gauge.rails.filter { it.up < Gauge.BALL_DIAMETER / 2 } else gauge.rails
            return Held(rails, if (alongUp < 0) frame.up.reverse() else frame.up, frame.right)
        }
        val nearer = gauge.rails.maxBy { it.across * alongRight }
        return Held(listOf(nearer), if (alongRight < 0) frame.right.reverse() else frame.right, frame.up)
    }

    /** Where supports may go along [track] at [gauge], gripping as [grips] allows: all along it, or only near [near], if given, within [within]. */
    fun placesAlong(
        track: Track,
        gauge: Gauge,
        grips: List<SupportGrip> = gripsOn(gauge),
        near: Vec3? = null,
        within: Double = 0.0,
    ): List<SupportPlace> {
        val count = ceil(track.length / SAMPLED_EVERY).toInt().coerceAtLeast(1)
        val samples = (0..count).map { track.length * it / count }.map { along -> along to track.pointAt(along) }
            .filter { (_, at) -> near == null || at.closerThan(near, within + BEARS_ON_A_CELL) }
        val passedThrough = samples.mapTo(HashSet()) { (_, at) -> BlockPos.containing(at) }
        val railsPassThrough = HashSet<BlockPos>()
        val places = mutableListOf<SupportPlace>()
        val placesOnOneRail = mutableListOf<SupportPlace>()
        for ((along, at) in samples) {
            val frame = track.frameAt(along)
            val toward = track.towardAt(along)
            if (gauge.hasTwoRails) gauge.rails.mapTo(railsPassThrough) { BlockPos.containing(at.add(frame.right.scale(it.across))) }
            for (grip in grips) {
                val isEndOn = abs(toward.dot(grip.away.unitVec3)) > MOST_END_ON
                if (isEndOn) continue
                val held = heldBy(grip, gauge, frame)
                val gripped = if (held.isTheNearerOfTwo) at.add(frame.right.scale(held.rails.single().across)) else at
                val place = SupportPlace(BlockPos.containing(gripped).relative(grip.away), grip, gripped, along)
                (if (held.isTheNearerOfTwo) placesOnOneRail else places) += place
            }
        }
        val clear = places.filter { it.cell !in passedThrough } + placesOnOneRail.filter { it.cell !in passedThrough && it.cell !in railsPassThrough }
        return clear.groupBy { it.cell to it.grip }.values.map { alike -> alike.minBy(::offTheMiddleOfItsCell) }
    }

    /** How far, squared, [place] grips from over the middle of its cell, seen from the side it grips. */
    private fun offTheMiddleOfItsCell(place: SupportPlace): Double {
        val fromTheMiddle = place.at.subtract(Vec3.atCenterOf(place.cell))
        val away = place.grip.away.unitVec3
        return fromTheMiddle.subtract(away.scale(fromTheMiddle.dot(away))).lengthSqr()
    }

    /** Where along [track] at [gauge] a support in [cell] gripping [grip] holds it, if it can stand there. */
    fun placeOf(track: Track, gauge: Gauge, cell: BlockPos, grip: SupportGrip): SupportPlace? =
        placesAlong(track, gauge, listOf(grip), near = Vec3.atCenterOf(cell)).firstOrNull { it.cell == cell }

    /** How supports may grip track at [gauge]: from any side, or only beneath a gravity track's ball. */
    fun gripsOn(gauge: Gauge): List<SupportGrip> = if (gauge.isGravity) listOf(SupportGrip.BOTTOM) else SupportGrip.entries

    /** A support as it is saved: its cell, the span's anchors, its grip and its look. */
    internal data class SupportAt(val cell: BlockPos, val spanned: List<BlockPos>, val grip: SupportGrip, val look: Optional<Block>) {
        companion object {
            val CODEC: Codec<SupportAt> = RecordCodecBuilder.create { instance ->
                instance.group(
                    BlockPos.CODEC.fieldOf("cell").forGetter(SupportAt::cell),
                    BlockPos.CODEC.listOf().fieldOf("span").forGetter(SupportAt::spanned),
                    SupportGrip.CODEC.fieldOf("grip").forGetter(SupportAt::grip),
                    BuiltInRegistries.BLOCK.byNameCodec().lenientOptionalFieldOf("look").forGetter(SupportAt::look),
                ).apply(instance, ::SupportAt)
            }
        }
    }
}
