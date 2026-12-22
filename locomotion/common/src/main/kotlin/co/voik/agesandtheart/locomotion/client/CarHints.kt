package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.Bound
import co.voik.agesandtheart.locomotion.DockBlock
import co.voik.agesandtheart.locomotion.DockPlans
import co.voik.agesandtheart.locomotion.Leg
import co.voik.agesandtheart.locomotion.LineRoutes
import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.LocomotionContent
import co.voik.agesandtheart.locomotion.RailLine
import co.voik.agesandtheart.locomotion.RestingPlaces
import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.CarBodyOf
import co.voik.agesandtheart.locomotion.body.Squared
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.CarRoom
import co.voik.agesandtheart.locomotion.ride.CarState
import co.voik.agesandtheart.locomotion.track.Mounting
import co.voik.agesandtheart.locomotion.track.Routes
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.core.BlockPos
import net.minecraft.resources.ResourceKey
import net.minecraft.util.LightCoordsUtil
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import org.joml.Quaternionf

/**
 * What a dock or an anchor shows of the car loaded into it: the car on line [lineId], the whole of it or only what is wrong,
 * where it lacks bogeys for the track beyond a transfer, and what is in its way. At an anchor it stands [towardTheNext] of
 * the way to the next anchor along its line, or where negative, to the one before.
 */
data class CarHint(
    val lineId: Int,
    val showsTheWholeCar: Boolean = true,
    val showsMissingBogeys: Boolean = true,
    val showsWhatIsInTheWay: Boolean = true,
    val towardTheNext: Double = 0.0,
)

/**
 * The cars loaded into docks and anchors, each drawn where it would stand: at a dock, as it comes to rest there; at an
 * anchor, held there or partway to the next. A client's own, kept until it leaves the world.
 */
object CarHints {
    private data class Key(val dimension: ResourceKey<Level>, val anchor: BlockPos)

    /** A hint as worked out to draw: the car's body standing as [pose], its cells in the way, what they are in, and the bogeys it lacks. */
    private class Shown(
        val body: CarBody,
        val pose: CarPose,
        val cellsInTheWay: Set<BlockPos>,
        val worldInTheWay: Set<BlockPos>,
        val missingBogeys: List<GhostBlock>,
    )

    private class Worked(val hint: CarHint, val line: RailLine, val body: CarBody, val at: Long, val shown: Shown?)

    private val hints = mutableMapOf<Key, CarHint>()
    private val worked = mutableMapOf<Key, Worked>()

    fun of(level: Level, anchor: BlockPos): CarHint? = hints[Key(level.dimension(), anchor)]

    fun set(level: Level, anchor: BlockPos, hint: CarHint?) {
        val key = Key(level.dimension(), anchor)
        if (hint == null) hints.remove(key) else hints[key] = hint
        worked.remove(key)
    }

    /** The cars on track that reaches [anchor], which it can show. */
    fun carsThrough(level: Level, anchor: BlockPos): List<RailLine> {
        val reached = Routes.reachedInOrder(LinesSeen.networkIn(level), anchor).toSet()
        return LinesSeen.linesIn(level).filter { line -> line.legs.any { leg -> leg.route.any { it in reached } } }.sortedBy { it.id }
    }

    fun forget() {
        hints.clear()
        worked.clear()
    }

    fun submit(poseStack: PoseStack, collector: SubmitNodeCollector, camera: Vec3) {
        val level = Minecraft.getInstance().level ?: return
        for ((key, hint) in hints) {
            val isNear = key.dimension == level.dimension() && key.anchor.distToCenterSqr(camera) < SHOWN_WITHIN * SHOWN_WITHIN
            if (!isNear) continue
            val shown = shownFor(key, hint, level) ?: continue
            submitShown(shown, hint, poseStack, collector, camera)
        }
    }

    /** [hint] at [key] worked out, again only when its car or line has changed or now and then for the blocks about it. */
    private fun shownFor(key: Key, hint: CarHint, level: Level): Shown? {
        val line = LinesSeen.line(level, hint.lineId) ?: return null
        val body = CarBodyOf.line(level, line)
        val known = worked[key]
        val isFresh = known != null && known.hint == hint && known.line == line && known.body === body &&
            level.gameTime - known.at in 0..<WORKED_AGAIN_EVERY
        if (known != null && isFresh) return known.shown
        val shown = workedOut(key.anchor, hint, line, body, level)
        worked[key] = Worked(hint, line, body, level.gameTime, shown)
        return shown
    }

    /** [line] as it runs through [anchor]: as it is where its legs do, or else laid along the way its car would go there. */
    private fun throughAnchor(line: RailLine, anchor: BlockPos, body: CarBody, level: Level): RailLine? {
        if (line.runsThrough(anchor)) return line
        val here = line.car.distanceAt(line.track, LinesSeen.clock.time)
        return LineRoutes.to(line, anchor, LinesSeen.networkIn(level), body, here)
    }

    private fun workedOut(anchor: BlockPos, hint: CarHint, seen: RailLine, body: CarBody, level: Level): Shown? {
        val line = throughAnchor(seen, anchor, body, level) ?: return null
        val legIndex = line.legs.indexOfFirst { anchor in it.route }.takeIf { it >= 0 } ?: return null
        val leg = line.legs[legIndex]
        val index = leg.route.indexOf(anchor)
        val anchorAt = leg.track.distanceToPoint(index)
        val time = LinesSeen.clock.time
        val isADock = level.getBlockState(anchor).block is DockBlock
        val heldAt = if (isADock) {
            val here = line.car.distanceAt(line.track, time)
            val dock = Bound(legIndex, anchorAt)
            RestingPlaces.at(line, body, dock, RestingPlaces.isHeadedOnward(line, dock, here)).at
        } else {
            val toward = hint.towardTheNext
            val neighbour = if (toward >= 0) index + 1 else index - 1
            val neighbourAt = leg.route.getOrNull(neighbour)?.let { leg.track.distanceToPoint(neighbour) } ?: anchorAt
            RestingPlaces.withItsBogeysOnTheTrack(line, body, legIndex, anchorAt + (neighbourAt - anchorAt) * kotlin.math.abs(toward))
        }
        val state = CarState(standingAt = heldAt, facesOnward = line.car.facesOnward)
        val onTrack = CarPose.of(leg.track, line.holdingFor(leg.mounting), state, time, isHeldRigid = true, besideFacing = leg.besideFacing)
        val pose = line.lockNow(time)?.applyTo(onTrack, state, time) ?: onTrack
        val (cells, world) = if (hint.showsWhatIsInTheWay) inTheWay(line, body, pose, level) else emptySet<BlockPos>() to emptySet()
        val missing = if (isADock && hint.showsMissingBogeys) missingBogeys(dockLegs(anchor, line, body, level), body) else emptyList()
        return Shown(body, pose, cells, world, missing)
    }

    /**
     * The cells of [body] standing as [pose] that a block in [level] cuts into as [CarRoom] judges it, and the blocks that do;
     * the car's own blocks, where it stands as them, are not in its way.
     */
    private fun inTheWay(line: RailLine, body: CarBody, pose: CarPose, level: Level): Pair<Set<BlockPos>, Set<BlockPos>> {
        val time = LinesSeen.clock.time
        val ownBlocks = if (StandingSeen.isStanding(level, line, body)) {
            Squared.of(line.poseAt(time), body)?.let { squared -> body.blocks.keys.map(squared::worldOf).toSet() }.orEmpty()
        } else {
            emptySet()
        }
        val cells = mutableSetOf<BlockPos>()
        val world = mutableSetOf<BlockPos>()
        for (cell in body.blocks.keys) {
            for (point in body.roomPointsIn(cell)) {
                val placed = pose.placeFromFloor(point)
                val position = BlockPos.containing(placed)
                val isInTheWay = position !in ownBlocks && CarRoom.isInsideABlock(placed, level, level::isLoaded)
                if (!isInTheWay) continue
                cells += cell
                world += position
            }
        }
        return cells to world
    }

    /**
     * The legs through [anchor] and across its transfers, each mounted as the car on [line] is known to have been on it, or
     * by a bogey of [body]'s for its gauge.
     */
    private fun dockLegs(anchor: BlockPos, line: RailLine, body: CarBody, level: Level): List<Leg> {
        val network = LinesSeen.networkIn(level)
        val chains = network.legsThrough(anchor)?.chains.orEmpty()
        return chains.map { chain ->
            val known = line.mountingKnownFor(chain)
            val held = body.holdings.firstOrNull { it.mounting.gauge == chain.gauge }?.mounting
            Leg(chain.anchors, network.trackOf(chain), known?.mounting ?: held ?: Mounting(chain.gauge, line.mounting.rail), known?.besideFacing)
        }
    }

    /** Ghosts of the bogeys [body] lacks to hold it on each of [legs] beyond a transfer, in its cells. */
    private fun missingBogeys(legs: List<Leg>, body: CarBody): List<GhostBlock> {
        val cellBox = body.box
        val boxMiddle = Vec3((cellBox.minX() + cellBox.maxX() + 1) / 2.0, (cellBox.minY() + cellBox.maxY() + 1) / 2.0, (cellBox.minZ() + cellBox.maxZ() + 1) / 2.0)
        return legs.indices.filter { body.holdingFor(legs[it].mounting) == null }.flatMap { index ->
            val neighbour = listOf(index - 1, index + 1).firstOrNull { it in legs.indices && body.holdingFor(legs[it].mounting) != null }
                ?: return@flatMap emptyList()
            val from = legs[neighbour]
            val holding = body.holdingFor(from.mounting) ?: return@flatMap emptyList()
            val reached = legs[index]
            val beyond = DockPlans.bogeysBeyond(
                from.track, holding, body.floorMiddle.subtract(holding.floor), from.besideFacing, index > neighbour,
                reached.track, reached.mounting.gauge, cellBox, boxMiddle,
            ) ?: return@flatMap emptyList()
            val bogey = LocomotionContent.bogeyFor(reached.mounting.gauge) ?: return@flatMap emptyList()
            beyond.cells.map { (cell, partner) ->
                GhostBlock(body.fromFloor(cell), bogey.mountedState(beyond.rail, DockPlans.along(beyond.runs).axis, partner), isWrong = false)
            }
        }
    }

    private fun submitShown(shown: Shown, hint: CarHint, poseStack: PoseStack, collector: SubmitNodeCollector, camera: Vec3) {
        val body = shown.body
        val drawnCells = if (hint.showsTheWholeCar) body.blocks.keys else shown.cellsInTheWay
        val ghosts = drawnCells.map { cell -> GhostBlock(body.fromFloor(cell), body.blocks.getValue(cell), isWrong = cell in shown.cellsInTheWay) } +
            shown.missingBogeys
        val floor = shown.pose.placeFromFloor().subtract(camera)
        poseStack.pushPose()
        poseStack.translate(floor.x, floor.y, floor.z)
        poseStack.rotate(Quaternionf(shown.pose.turned))
        GhostBlocks.submit(ghosts, poseStack, collector)
        poseStack.popPose()
        if (shown.worldInTheWay.isEmpty()) return
        val look = TrackLook.GHOST_WRONG
        collector.submitCustomGeometry(poseStack, TrackDrawing.renderTypeFor(look)) { pose, buffer ->
            for (position in shown.worldInTheWay) {
                Boxes.box(pose, buffer, LightCoordsUtil.FULL_BRIGHT, AABB(position).inflate(BLOCK_OUTSET).move(camera.reverse()), look.colour)
            }
        }
    }

    /** How near a dock or anchor the camera must be for its car to be drawn, in blocks. */
    private const val SHOWN_WITHIN = 160.0

    /** How often a hint looks again at the blocks about it, in ticks. */
    private const val WORKED_AGAIN_EVERY = 10L

    /** How far past a block in the way its red box stands, so it shows over the block's own faces. */
    private const val BLOCK_OUTSET = 0.01
}
