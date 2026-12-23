package co.voik.agesandtheart.locomotion.track

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.util.StringRepresentable
import net.minecraft.world.level.block.Block
import net.minecraft.world.phys.Vec3
import java.util.Optional
import kotlin.math.ceil

/** Which half of its rail a support closes round: the bottom, from the cell beneath, or the top, from the cell over it. */
enum class SupportGrip(private val key: String) : StringRepresentable {
    BOTTOM("bottom"),
    TOP("top"),
    ;

    override fun getSerializedName(): String = key

    companion object {
        val CODEC: Codec<SupportGrip> = StringRepresentable.fromEnum { SupportGrip.entries.toTypedArray() }
    }
}

/** A support standing by the span between the anchors [spanned], closing round its rails' [grip] half, drawn in [look]'s texture where it has one. */
data class RailSupport(val spanned: Set<BlockPos>, val grip: SupportGrip, val look: Block? = null)

/** A cell a support can go in beside a span, the half of the rail it grips from there, and where on the track's line it grips, [along] the span. */
data class SupportPlace(val cell: BlockPos, val grip: SupportGrip, val at: Vec3, val along: Double)

/**
 * Where supports go along a span: in the cell just beneath or just over each cell the track's line passes through, gripping
 * it where it passes nearest that cell's middle, seen from above; never in a cell the track itself passes through.
 */
object RailSupports {
    private const val SAMPLED_EVERY = 1.0 / 16

    /** Where supports gripping as [grips] allows may go along [track]. */
    fun placesAlong(track: Track, grips: List<SupportGrip> = SupportGrip.entries): List<SupportPlace> {
        val count = ceil(track.length / SAMPLED_EVERY).toInt().coerceAtLeast(1)
        val samples = (0..count).map { track.length * it / count }.map { along -> along to track.pointAt(along) }
        val passedThrough = samples.mapTo(HashSet()) { (_, at) -> BlockPos.containing(at) }
        fun offTheMiddleOf(cell: BlockPos, at: Vec3): Double {
            val acrossX = at.x - (cell.x + HALF)
            val acrossZ = at.z - (cell.z + HALF)
            return acrossX * acrossX + acrossZ * acrossZ
        }
        val candidates = samples.flatMap { (along, at) ->
            val holding = BlockPos.containing(at)
            grips.map { grip -> SupportPlace(cellFor(holding, grip), grip, at, along) }
        }
        return candidates.filter { it.cell !in passedThrough }
            .groupBy { it.cell to it.grip }
            .values.map { places -> places.minBy { offTheMiddleOf(it.cell, it.at) } }
    }

    /** Where along [track] a support in [cell] gripping [grip] holds it, if it can stand there. */
    fun placeOf(track: Track, cell: BlockPos, grip: SupportGrip): SupportPlace? =
        placesAlong(track, listOf(grip)).firstOrNull { it.cell == cell }

    /** How supports may grip track at [gauge]: beneath or over it, or only beneath a gravity track's ball. */
    fun gripsOn(gauge: Gauge): List<SupportGrip> = if (gauge.isGravity) listOf(SupportGrip.BOTTOM) else SupportGrip.entries

    private fun cellFor(holding: BlockPos, grip: SupportGrip): BlockPos = when (grip) {
        SupportGrip.BOTTOM -> holding.below()
        SupportGrip.TOP -> holding.above()
    }

    private const val HALF = 0.5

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
