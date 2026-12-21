package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Track
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.Mth
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.phys.Vec3
import java.util.Random
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The layout `/locomotion stress overworld` lays over real ground: stations of two platforms either side of a through
 * track, whose middle is a holding dock where asked for, scattered on a jittered grid, each joined to its neighbours by track that weaves and rises and falls with the land, some diagonally, with a
 * junction wherever two of those ways would cross; and the way the cars take cut clear of the ground and the trees.
 */
object StressOverworld {
    /** What was laid: the docks cars may be sent to, how many stations and junctions, and how many spans were refused. */
    class Laid(val docks: List<BlockPos>, val stations: Int, val junctions: Int, val anchors: Int, val refused: Int)

    private class Node(val x: Double, val z: Double, val isAStation: Boolean) {
        var axis = 0.0
        var y = 0
    }

    private class Way(val from: Int, val to: Int, val isExtra: Boolean)

    /** How far a station's edges (and the way they take) say it is across, for the area it is laid over. */
    fun widthOf(stationCount: Int): Int = gridSizeOf(stationCount) * CELL

    private fun gridSizeOf(stationCount: Int) = ceil(sqrt(stationCount.toDouble())).toInt()

    fun lay(level: ServerLevel, origin: BlockPos, stationCount: Int, docksEach: Int, gauge: Gauge, seed: Long, withHoldingDocks: Boolean): Laid {
        val random = Random(seed)
        val nodes = stationsOver(origin, stationCount, random)
        val ways = joined(nodes, stationCount, random)
        splitWhereTheyCross(nodes, ways)
        aimEach(nodes, ways)
        dropWhatOverfillsASide(nodes, ways)
        return Laying(level, nodes, ways, docksEach, gauge, random, withHoldingDocks).lay()
    }

    private fun stationsOver(origin: BlockPos, count: Int, random: Random): MutableList<Node> {
        val size = gridSizeOf(count)
        return MutableList(count) { index ->
            val x = origin.x + (index % size + HALF) * CELL + (random.nextDouble() - HALF) * CELL * JITTER
            val z = origin.z + (index / size + HALF) * CELL + (random.nextDouble() - HALF) * CELL * JITTER
            Node(x, z, isAStation = true)
        }
    }

    /** Each station joined to most of its neighbours across and along, and to some diagonally; always all of them reachable. */
    private fun joined(nodes: List<Node>, count: Int, random: Random): MutableList<Way> {
        val size = gridSizeOf(count)
        fun at(column: Int, row: Int): Int? = (row * size + column).takeIf { column in 0..<size && row >= 0 && it < count }
        val straight = mutableListOf<Way>()
        val diagonal = mutableListOf<Way>()
        for (index in 0..<count) {
            val column = index % size
            val row = index / size
            at(column + 1, row)?.let { straight += Way(index, it, isExtra = false) }
            at(column, row + 1)?.let { straight += Way(index, it, isExtra = false) }
            at(column + 1, row + 1)?.let { diagonal += Way(index, it, isExtra = true) }
            at(column - 1, row + 1)?.let { diagonal += Way(index, it, isExtra = true) }
        }
        val groups = IntArray(nodes.size) { it }
        fun groupOf(index: Int): Int = if (groups[index] == index) index else groupOf(groups[index]).also { groups[index] = it }
        fun join(way: Way): Boolean {
            val one = groupOf(way.from)
            val other = groupOf(way.to)
            if (one == other) return false
            groups[one] = other
            return true
        }
        val chosen = straight.filter { random.nextDouble() < STRAIGHT_CHANCE }.toMutableList()
        chosen.forEach(::join)
        straight.filter { it !in chosen && join(it) }.forEach(chosen::add)
        chosen += diagonal.filter { random.nextDouble() < DIAGONAL_CHANCE }
        return chosen
    }

    /** Two ways crossing meet at a junction there instead; an extra way crossing too near a station is left out. */
    private fun splitWhereTheyCross(nodes: MutableList<Node>, ways: MutableList<Way>) {
        var crossing = findACrossing(nodes, ways)
        while (crossing != null) {
            val (one, other, at) = crossing
            val isNearAnEnd = listOf(one.from, one.to, other.from, other.to).any { hypot(nodes[it].x - at.x, nodes[it].z - at.z) < NEAREST_JUNCTION }
            ways.remove(one)
            ways.remove(other)
            val keptWhole = when {
                !isNearAnEnd -> null
                one.isExtra -> other
                other.isExtra -> one
                else -> null
            }
            if (keptWhole != null) {
                ways += keptWhole
            } else {
                nodes += Node(at.x, at.z, isAStation = false)
                val junction = nodes.lastIndex
                for (way in listOf(one, other)) {
                    ways += Way(way.from, junction, way.isExtra)
                    ways += Way(junction, way.to, way.isExtra)
                }
            }
            crossing = findACrossing(nodes, ways)
        }
    }

    private fun findACrossing(nodes: List<Node>, ways: List<Way>): Triple<Way, Way, Vec3>? {
        for (first in ways.indices) for (second in first + 1..<ways.size) {
            val one = ways[first]
            val other = ways[second]
            val sharesAnEnd = one.from == other.from || one.from == other.to || one.to == other.from || one.to == other.to
            if (sharesAnEnd) continue
            val at = crossingOf(nodes[one.from], nodes[one.to], nodes[other.from], nodes[other.to]) ?: continue
            return Triple(one, other, at)
        }
        return null
    }

    private fun crossingOf(a: Node, b: Node, c: Node, d: Node): Vec3? {
        val denominator = (b.x - a.x) * (d.z - c.z) - (b.z - a.z) * (d.x - c.x)
        if (abs(denominator) < NEARLY_PARALLEL) return null
        val alongFirst = ((c.x - a.x) * (d.z - c.z) - (c.z - a.z) * (d.x - c.x)) / denominator
        val alongSecond = ((c.x - a.x) * (b.z - a.z) - (c.z - a.z) * (b.x - a.x)) / denominator
        val isWithinBoth = alongFirst in 0.0..1.0 && alongSecond in 0.0..1.0
        return if (isWithinBoth) Vec3(a.x + (b.x - a.x) * alongFirst, 0.0, a.z + (b.z - a.z) * alongFirst) else null
    }

    /** Each node aimed along the line its ways most nearly run on, either way. */
    private fun aimEach(nodes: List<Node>, ways: List<Way>) {
        for ((index, node) in nodes.withIndex()) {
            val angles = ways.mapNotNull { angleLeaving(nodes, it, index) }
            node.axis = HALF * atan2(angles.sumOf { sin(2 * it) }, angles.sumOf { cos(2 * it) })
        }
    }

    private fun angleLeaving(nodes: List<Node>, way: Way, index: Int): Double? {
        val across = when (index) {
            way.from -> nodes[way.to]
            way.to -> nodes[way.from]
            else -> return null
        }
        val node = nodes[index]
        return atan2(across.z - node.z, across.x - node.x)
    }

    private fun sideOf(nodes: List<Node>, way: Way, index: Int): Int {
        val angle = angleLeaving(nodes, way, index) ?: return 0
        return if (cos(angle - nodes[index].axis) >= 0) 1 else -1
    }

    /** Extra ways past the three a side of a node takes, left out. */
    private fun dropWhatOverfillsASide(nodes: List<Node>, ways: MutableList<Way>) {
        for (index in nodes.indices) for (side in listOf(1, -1)) {
            val onTheSide = ways.filter { (it.from == index || it.to == index) && sideOf(nodes, it, index) == side }
            onTheSide.filter { it.isExtra }.take((onTheSide.size - SPANS_A_SIDE).coerceAtLeast(0)).forEach(ways::remove)
        }
    }

    /** The blocks and spans of one layout, put in [level]. */
    private class Laying(
        private val level: ServerLevel,
        private val nodes: List<Node>,
        private val ways: List<Way>,
        private val docksEach: Int,
        private val gauge: Gauge,
        private val random: Random,
        private val withHoldingDocks: Boolean,
    ) {
        private val tracks = Tracks.of(level)
        private val placed = HashSet<BlockPos>()
        private val linked = mutableListOf<Pair<BlockPos, BlockPos>>()
        private val docks = mutableListOf<BlockPos>()
        private var refused = 0

        private fun along(node: Node) = Vec3(cos(node.axis), 0.0, sin(node.axis))
        private fun across(node: Node) = Vec3(-sin(node.axis), 0.0, cos(node.axis))
        private fun ground(x: Double, z: Double) = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(x), Mth.floor(z))

        private val stationHalf = (docksEach - 1) * DOCK_SPACING / 2.0

        /** Where node [index]'s anchor on [side] is: a junction's one, or the throat at that end of a station. */
        private fun anchorOn(index: Int, side: Int): Vec3 {
            val node = nodes[index]
            val reach = if (node.isAStation) stationHalf + THROAT_LEAD else 0.0
            return Vec3(node.x, 0.0, node.z).add(along(node).scale(side * reach))
        }

        private fun dockAt(node: Node, platform: Int, dock: Int): Vec3 =
            Vec3(node.x, 0.0, node.z)
                .add(along(node).scale(dock * DOCK_SPACING - stationHalf))
                .add(across(node).scale((platform - (PLATFORMS - 1) / 2.0) * PLATFORM_GAP))

        fun lay(): Laid {
            for ((index, node) in nodes.withIndex()) node.y = heightOf(index)
            val leads = HashMap<Pair<Int, Way>, BlockPos>()
            for ((index, node) in nodes.withIndex()) {
                val anchors = if (node.isAStation) layStation(index) else place(anchorOn(index, 1), node.y, isADock = false, node).let { mapOf(1 to it, -1 to it) }
                for (side in listOf(1, -1)) {
                    val onTheSide = ways.filter { (it.from == index || it.to == index) && sideOf(nodes, it, index) == side }
                    val spread = onTheSide.sortedBy { way -> turnFrom(index, side, way) }
                    val anchor = anchors.getValue(side)
                    for ((order, way) in spread.withIndex()) {
                        val offset = (order - (spread.size - 1) / 2.0) * LEAD_SPREAD
                        val lead = anchorOn(index, side).add(along(node).scale(side * LEAD)).add(across(node).scale(offset))
                        val leadAt = place(lead, node.y, isADock = false, node)
                        link(anchor, leadAt)
                        leads[index to way] = leadAt
                    }
                }
            }
            for (way in ways) {
                val start = leads[way.from to way] ?: continue
                val end = leads[way.to to way] ?: continue
                layWay(start, end)
            }
            clearTheWay()
            return Laid(docks, nodes.count { it.isAStation }, nodes.count { !it.isAStation }, placed.size, refused)
        }

        /** How far the way leaving node [index] on [side] turns from straight out, signed so that leads beside each other do not cross. */
        private fun turnFrom(index: Int, side: Int, way: Way): Double {
            val angle = angleLeaving(nodes, way, index) ?: return 0.0
            val outward = nodes[index].axis + if (side > 0) 0.0 else Math.PI
            return Mth.wrapDegrees(Math.toDegrees(angle - outward))
        }

        private fun heightOf(index: Int): Int {
            val node = nodes[index]
            if (!node.isAStation) return ground(node.x, node.z)
            val samples = (0..<PLATFORMS).flatMap { platform -> (0..<docksEach).map { dockAt(node, platform, it) } } +
                listOf(anchorOn(index, 1), anchorOn(index, -1))
            return samples.map { ground(it.x, it.z) }.sorted()[samples.size / 2]
        }

        /** Station [index]'s platforms and the throat at each end, by the side each is on. */
        private fun layStation(index: Int): Map<Int, BlockPos> {
            val node = nodes[index]
            val back = place(anchorOn(index, -1), node.y, isADock = false, node)
            val front = place(anchorOn(index, 1), node.y, isADock = false, node)
            for (platform in PLATFORM_ORDER) {
                val isTheThroughTrack = platform == THROUGH_TRACK
                val platformDocks = if (isTheThroughTrack) {
                    val middle = dockAt(node, platform, 0).lerp(dockAt(node, platform, docksEach - 1), HALF)
                    listOf(place(middle, node.y, isADock = false, node, isAHoldingDock = withHoldingDocks))
                } else {
                    (0..<docksEach).map { place(dockAt(node, platform, it), node.y, isADock = true, node) }
                }
                if (!isTheThroughTrack) docks += platformDocks
                (listOf(back) + platformDocks + front).zipWithNext().forEach { (from, to) -> link(from, to) }
            }
            return mapOf(1 to front, -1 to back)
        }

        /** Track from [start] to [end], weaving either side of the straight way between them and following the ground. */
        private fun layWay(start: BlockPos, end: BlockPos) {
            val from = Vec3.atCenterOf(start)
            val to = Vec3.atCenterOf(end)
            val length = hypot(to.x - from.x, to.z - from.z)
            val pieces = ceil(length / WAY_SPAN).toInt().coerceAtLeast(1)
            val sideways = Vec3(-(to.z - from.z), 0.0, to.x - from.x).normalize()
            val swing = random.nextDouble() * length * MOST_SWING
            val waves = 1 + random.nextInt(2)
            val points = (1..<pieces).map { piece ->
                val share = piece.toDouble() / pieces
                from.lerp(to, share).add(sideways.scale(swing * sin(Math.PI * share * waves)))
            }
            val heights = smoothed(listOf(start.y.toDouble()) + points.map { ground(it.x, it.z).toDouble() } + end.y.toDouble(), length / pieces)
            val anchors = listOf(start) + points.mapIndexed { order, point -> place(point, heights[order + 1].toInt(), isADock = false, null) } + end
            anchors.zipWithNext().forEach { (one, other) -> link(one, other) }
        }

        /** [heights] eased, the ends kept, and held to a grade a car can climb. */
        private fun smoothed(heights: List<Double>, step: Double): List<Double> {
            val eased = heights.indices.map { index ->
                if (index == 0 || index == heights.lastIndex) heights[index]
                else heights.subList((index - 2).coerceAtLeast(0), (index + 3).coerceAtMost(heights.size)).average()
            }.toMutableList()
            val steepest = step * STEEPEST_GRADE
            val isClimbable = abs(eased.last() - eased.first()) <= steepest * eased.lastIndex
            if (!isClimbable) return eased.indices.map { eased.first() + (eased.last() - eased.first()) * it / eased.lastIndex }
            repeat(GRADING_PASSES) {
                for (index in 1..<eased.lastIndex) eased[index] = eased[index].coerceIn(eased[index - 1] - steepest, eased[index - 1] + steepest)
                for (index in eased.lastIndex - 1 downTo 1) eased[index] = eased[index].coerceIn(eased[index + 1] - steepest, eased[index + 1] + steepest)
            }
            return eased
        }

        private fun place(at: Vec3, y: Int, isADock: Boolean, facingFrom: Node?, isAHoldingDock: Boolean = false): BlockPos {
            var position = BlockPos(Mth.floor(at.x), y, Mth.floor(at.z))
            while (position in placed) position = position.above()
            placed += position
            val state = if (isADock && facingFrom != null) {
                val side = across(facingFrom)
                LocomotionContent.DOCK_BLOCK.defaultBlockState().setValue(DockBlock.FACING, Direction.getApproximateNearest(side))
            } else if (isAHoldingDock) {
                LocomotionContent.HOLDING_DOCK_BLOCK.defaultBlockState()
            } else {
                LocomotionContent.TRACK_ANCHOR_BLOCK.defaultBlockState()
            }
            level.setBlockAndUpdate(position, state)
            return position
        }

        private fun link(from: BlockPos, to: BlockPos) {
            val refusal = tracks.link(from, to, gauge, level, longest = Double.MAX_VALUE, holdsLaidTrack = false)
            if (refusal == null) linked += from to to else refused++
        }

        /** The room a car takes along every span laid, cut out of the ground: as a player would cut a way through. */
        private fun clearTheWay() {
            val network = tracks.network
            val anchors = network.anchors
            for ((from, to) in linked) {
                val link = network.linksAt(from).firstOrNull { it.touches(to) } ?: continue
                val track = Track(network.pointsOf(link))
                var distance = 0.0
                while (distance <= track.length) {
                    val point = track.pointAt(distance)
                    val toward = track.towardAt(distance)
                    val right = Vec3(-toward.z, 0.0, toward.x).normalize()
                    for (sideways in -CLEARED_EACH_SIDE..CLEARED_EACH_SIDE) for (up in -CLEARED_BELOW..CLEARED_HEIGHT) {
                        val cell = BlockPos.containing(point.add(right.scale(sideways.toDouble())).add(0.0, up.toDouble(), 0.0))
                        if (cell in anchors || level.getBlockState(cell).isAir) continue
                        level.setBlock(cell, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS)
                    }
                    distance += CLEARED_EVERY
                }
            }
        }
    }

    private const val CELL = 160
    private const val HALF = 0.5
    private const val JITTER = 0.5
    private const val STRAIGHT_CHANCE = 0.85
    private const val DIAGONAL_CHANCE = 0.4
    private const val NEAREST_JUNCTION = 60.0
    private const val NEARLY_PARALLEL = 1.0e-9
    private const val SPANS_A_SIDE = 3
    private const val PLATFORMS = 3
    private val PLATFORM_ORDER = listOf(1, 0, 2)

    /** The middle of the three, run straight through a station past the platforms either side. */
    private const val THROUGH_TRACK = 1
    private const val PLATFORM_GAP = 5.0
    private const val DOCK_SPACING = 12.0
    private const val THROAT_LEAD = 20.0
    private const val LEAD = 16.0
    private const val LEAD_SPREAD = 6.0
    private const val WAY_SPAN = 20.0
    private const val MOST_SWING = 0.12
    private const val STEEPEST_GRADE = 0.25
    private const val CLEARED_EACH_SIDE = 3
    private const val CLEARED_HEIGHT = 5
    private const val CLEARED_BELOW = 1
    private const val GRADING_PASSES = 8
    private const val CLEARED_EVERY = 0.5
}
