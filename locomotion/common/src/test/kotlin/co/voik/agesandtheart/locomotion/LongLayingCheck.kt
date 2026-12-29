package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.track.AnchorTurn
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Leaving
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import io.kotest.core.spec.style.FunSpec
import net.minecraft.SharedConstants
import net.minecraft.core.BlockPos
import net.minecraft.server.Bootstrap
import net.minecraft.world.level.EmptyBlockGetter

/** Track laid further than one span reaches: several along the curve one would take, as `notes/rail-cars.md` rules it. */
class LongLayingCheck : FunSpec({
    SharedConstants.tryDetectVersion()
    Bootstrap.bootStrap()
    val before = BlockPos(0, 80, -10)
    val from = BlockPos(0, 80, 0)

    fun laying(to: BlockPos, gauge: Gauge = Gauge.STANDARD, isOnFromTrack: Boolean = true): Pair<LayingPreview, LayingPreview> {
        val start = TrackNetwork(setOf(before, from), emptyList()).let { if (isOnFromTrack) it.withLink(before, from, gauge).first else it }
        fun preview(lay: (TrackNetwork) -> LayingPreview) = lay(start)
        val split = preview { LayingPreview.of(it, from, to, gauge, AnchorTurn.NONE, EmptyBlockGetter.INSTANCE, null, Leaving.FREE_SIDE) }
        val whole = preview {
            LayingPreview.ofOneSpan(it, from, to, gauge, AnchorTurn.NONE, EmptyBlockGetter.INSTANCE, null, Leaving.FREE_SIDE, longest = Double.POSITIVE_INFINITY)
        }
        return split to whole
    }

    val destinations = mapOf(
        "straight on" to BlockPos(0, 80, 64),
        "round a bend" to BlockPos(50, 80, 50),
        "round a bend and up" to BlockPos(-60, 92, 70),
    )
    for ((name, to) in destinations) for (gauge in listOf(Gauge.STANDARD, Gauge.WIDE)) {
        test("${gauge.name} track laid far $name follows the curve one span would, none of it longer than a span may be") {
            val (split, whole) = laying(to, gauge)
            check(split.problem == null) { "refused: ${split.problem}" }
            val anchors = listOf(from) + split.inBetween.map { it.at } + to
            check(anchors.size > 2)
            check(anchors.zipWithNext().all { (start, end) -> LongLaying.isWithinASpan(start, end) }) { "too long a span: $anchors" }
            val curve = whole.spans.first { it.link.touches(from) && it.link.touches(to) }.track
            val along = (0..(curve.length * 10).toInt()).map { curve.pointAt(it / 10.0) }
            val pieces = anchors.zipWithNext().map { (start, end) -> split.spans.first { it.link.touches(start) && it.link.touches(end) }.track }
            val furthestOff = pieces.maxOf { piece -> (0..piece.length.toInt()).maxOf { at -> along.minOf(piece.pointAt(at.toDouble())::distanceTo) } }
            check(furthestOff < 0.5) { "$furthestOff blocks off the curve" }
            val kink = pieces.zipWithNext().minOf { (one, next) -> one.towardAt(one.length).dot(next.towardAt(0.0)) }
            check(kink > 0.9999) { "the track kinks between spans: $kink" }
        }
    }

    test("a shaft further than one span reaches runs straight up") {
        val top = BlockPos(0, 150, 0)
        val (split, _) = laying(top, isOnFromTrack = false)
        check(split.problem == null) { "refused: ${split.problem}" }
        check(split.inBetween.all { it.at.x == 0 && it.at.z == 0 && it.turn.isNone }) { "off the shaft: ${split.inBetween}" }
        check(split.spans.none { it.track.bends })
    }

    test("a straight course's legs are laid in several spans where they are too long") {
        val start = TrackNetwork(setOf(from), emptyList())
        for (mode in LayingMode.entries.filter { it.isStraight }) {
            val course = StraightCourses.of(start, from, BlockPos(45, 80, 90), Gauge.STANDARD, mode, AnchorTurn.NONE, EmptyBlockGetter.INSTANCE, null, Leaving.FREE_SIDE)
            check(course.problem == null) { "$mode refused: ${course.problem}" }
            val preview = course.asPreview(from, BlockPos(45, 80, 90), start)
            check(preview.spans.all { LongLaying.isWithinASpan(it.link.from.anchor, it.link.to.anchor) })
            check(preview.spansLaid == preview.spans.size && preview.spansLaid == course.spansLaid) { "${preview.spansLaid} counted, ${preview.spans.size} laid" }
        }
    }
})
