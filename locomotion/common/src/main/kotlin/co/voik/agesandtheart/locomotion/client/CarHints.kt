package co.voik.agesandtheart.locomotion.client

import net.minecraft.client.renderer.state.level.CameraRenderState
import co.voik.agesandtheart.locomotion.BogeysWanted
import co.voik.agesandtheart.locomotion.Bound
import co.voik.agesandtheart.locomotion.DockBlock
import co.voik.agesandtheart.locomotion.LineRoutes
import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.LocomotionContent
import co.voik.agesandtheart.locomotion.RailLine
import co.voik.agesandtheart.locomotion.RestingPlaces
import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.CarBodyOf
import co.voik.agesandtheart.locomotion.body.CarsAsBlocks
import co.voik.agesandtheart.locomotion.body.PlatformPlates
import co.voik.agesandtheart.locomotion.body.Squared
import co.voik.agesandtheart.locomotion.body.StopPlateBlock
import co.voik.agesandtheart.locomotion.track.BuildingSide
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.CarRoom
import co.voik.agesandtheart.locomotion.ride.CarState
import co.voik.agesandtheart.locomotion.track.Chain
import co.voik.agesandtheart.locomotion.track.Held
import co.voik.agesandtheart.locomotion.track.Routes
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.core.BlockPos
import net.minecraft.resources.ResourceKey
import net.minecraft.util.LightCoordsUtil
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import org.joml.Quaternionf
import kotlin.math.abs

/**
 * What a dock or an anchor shows of the car picked there, the one on line [lineId], each by itself and none until it is chosen:
 * the car, where it lacks bogeys for the track beyond a transfer, and what is in its way. It stands [towardTheNext] of the way on to
 * the next anchor along its line, or where negative, back to the one before. It is shown facing as it would come there, or the
 * other way where [isTurnedRound], and at a dock come from where it is, or from the other side where [comesFromTheOtherSide].
 */
data class CarHint(
    val lineId: Int,
    val showsTheCar: Boolean = false,
    val showsMissingBogeys: Boolean = false,
    val showsWhatIsInTheWay: Boolean = false,
    val towardTheNext: Double = 0.0,
    val isTurnedRound: Boolean = false,
    val comesFromTheOtherSide: Boolean = false,
) {
    val showsAnything: Boolean get() = showsTheCar || showsMissingBogeys || showsWhatIsInTheWay
}

/**
 * The cars loaded into docks and anchors, each drawn where it would stand: at a dock, as it comes to rest there, and at an
 * anchor, held there; or partway from there to the next. A client's own, kept until it leaves the world.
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

    /** The hint last set anywhere, whose choice of what to show the next car picked starts with. */
    private var lastSet: CarHint? = null

    /** A hint for the car on line [lineId], just picked, showing what was last chosen to be shown. */
    fun picked(lineId: Int): CarHint {
        val last = lastSet ?: return CarHint(lineId)
        return CarHint(lineId, last.showsTheCar, last.showsMissingBogeys, last.showsWhatIsInTheWay)
    }

    fun of(level: Level, anchor: BlockPos): CarHint? = hints[Key(level.dimension(), anchor)]

    fun set(level: Level, anchor: BlockPos, hint: CarHint?) {
        val key = Key(level.dimension(), anchor)
        if (hint == null) hints.remove(key) else hints[key] = hint
        if (hint != null) lastSet = hint
        worked.remove(key)
    }

    /** The cars on track that reaches [anchor], which it can show. */
    fun carsThrough(level: Level, anchor: BlockPos): List<RailLine> {
        val reached = Routes.reachedInOrder(LinesSeen.networkIn(level), anchor).toSet()
        return LinesSeen.linesIn(level).filter { line -> line.legs.any { leg -> leg.route.any { it in reached } } }.sortedBy { it.id }
    }

    fun forget() {
        hints.clear()
        lastSet = null
        worked.clear()
    }

    fun submit(poseStack: PoseStack, collector: SubmitNodeCollector, view: CameraRenderState) {
        val level = Minecraft.getInstance().level ?: return
        for ((key, hint) in hints) {
            val isNear = key.dimension == level.dimension() && key.anchor.distToCenterSqr(view.pos) < SHOWN_WITHIN * SHOWN_WITHIN
            if (!isNear || !hint.showsAnything) continue
            val shown = shownFor(key, hint, level) ?: continue
            val fittings = LinesSeen.line(level, hint.lineId)?.takeIf { hint.showsTheCar }?.let { CarFittings.ofLine(it, shown.body, level) }
            submitShown(shown, hint, fittings ?: CarFittings.NONE, poseStack, collector, view)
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

    /** Whether a car on track that reaches [dock] would stop there over a rail support, and so stay a car. */
    fun wouldStopOverASupport(level: Level, dock: BlockPos): Boolean = carsThrough(level, dock).any { line ->
        val body = CarBodyOf.line(level, line)
        val squared = stoodAt(dock, CarHint(line.id), line, body, level)?.let { Squared.of(it.pose, body) }
        squared != null && CarsAsBlocks.overlapsASupport(body, squared, level)
    }

    /** The stop plates of the platform at [dock], as this client sees them. */
    private fun platformSeenAt(dock: BlockPos, level: Level): List<BlockPos> {
        val time = LinesSeen.clock.time
        val reach = BuildingSide.reachAbout(dock)
        val plates = BlockPos.betweenClosed(reach.minX(), reach.minY(), reach.minZ(), reach.maxX(), reach.maxY(), reach.maxZ())
            .filter { level.getBlockState(it).block is StopPlateBlock }.map(BlockPos::immutable)
        if (plates.isEmpty()) return emptyList()
        val standing = LinesSeen.linesIn(level).mapNotNull { line ->
            val body = CarBodyOf.line(level, line)
            Squared.of(line.poseAt(time), body)?.takeIf { StandingSeen.isStanding(level, line, body) }?.let { it to body }
        }
        return PlatformPlates.ofThePlatform(dock, plates, LinesSeen.networkIn(level)) { plate ->
            standing.any { (squared, body) -> PlatformPlates.isACars(plate, squared, body) }
        }
    }

    /** A car stood as [pose], held on leg [legIndex] of [line]. */
    private class Stood(val line: RailLine, val legIndex: Int, val pose: CarPose)

    /** Where the car on [seen], built of [body], would stand at [anchor] as [hint] says, or as far on from it as that says. */
    private fun stoodAt(anchor: BlockPos, hint: CarHint, seen: RailLine, body: CarBody, level: Level): Stood? {
        val towardTheNext = hint.towardTheNext
        val laid = throughAnchor(seen, anchor, body, level) ?: return null
        val line = if (hint.isTurnedRound) laid.copy(car = laid.car.copy(facesOnward = !laid.car.facesOnward)) else laid
        val legIndex = line.legs.indexOfFirst { anchor in it.route }.takeIf { it >= 0 } ?: return null
        val leg = line.legs[legIndex]
        val index = leg.route.indexOf(anchor)
        val anchorAt = leg.track.distanceToPoint(index)
        val time = LinesSeen.clock.time
        val isADock = level.getBlockState(anchor).block is DockBlock
        val standsHereAt = if (isADock) {
            val here = line.car.distanceAt(line.track, time)
            val dock = Bound(legIndex, anchorAt)
            val isOnward = RestingPlaces.isHeadedOnward(laid, dock, here) != hint.comesFromTheOtherSide
            val platform = if (body.stopPlates.isEmpty()) emptyList() else platformSeenAt(anchor, level)
            RestingPlaces.at(line, body, dock, isOnward, level, platform).at
        } else {
            anchorAt
        }
        val neighbour = if (towardTheNext >= 0) index + 1 else index - 1
        val neighbourAt = leg.route.getOrNull(neighbour)?.let { leg.track.distanceToPoint(neighbour) } ?: anchorAt
        val movedBy = (neighbourAt - anchorAt) * abs(towardTheNext)
        val heldAt = if (isADock && towardTheNext == 0.0) standsHereAt else RestingPlaces.withItsBogeysOnTheTrack(line, body, legIndex, standsHereAt + movedBy)
        val state = CarState(standingAt = heldAt, facesOnward = line.facesOnwardOn(legIndex))
        val onTrack = CarPose.of(leg.track, line.holdingFor(leg.mounting), state, time, isHeldRigid = true, besideFacing = leg.besideFacing)
        return Stood(line, legIndex, line.lockNow(time)?.applyTo(onTrack, state, time) ?: onTrack)
    }

    private fun workedOut(anchor: BlockPos, hint: CarHint, seen: RailLine, body: CarBody, level: Level): Shown? {
        val stood = stoodAt(anchor, hint, seen, body, level) ?: return null
        val line = stood.line
        val pose = stood.pose
        val (cells, world) = if (hint.showsWhatIsInTheWay) inTheWay(line, body, pose, level) else emptySet<BlockPos>() to emptySet()
        val missing = if (hint.showsMissingBogeys) missingBogeys(anchor, line, stood.legIndex, body, level) else emptyList()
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

    /** Ghosts of the bogeys [body] lacks to go on from [anchor], on leg [legIndex] of [line], across the transfers it can reach, in its cells. */
    private fun missingBogeys(anchor: BlockPos, line: RailLine, legIndex: Int, body: CarBody, level: Level): List<GhostBlock> {
        val network = LinesSeen.networkIn(level)
        val leg = line.legs[legIndex]
        val held = Held(leg.mounting, leg.besideFacing)
        val settings = BogeysWanted.settingsAt(anchor, Chain(leg.route, leg.mounting.gauge), network, held, line.facesOnwardOn(legIndex))
        return BogeysWanted(network, LocomotionContent::bogeyFor).by(body, settings).flatMap { place ->
            val bogey = LocomotionContent.bogeyFor(place.mounting.gauge) ?: return@flatMap emptyList()
            place.statesOf(bogey).map { (cell, state) -> GhostBlock(body.fromFloor(cell), state, isWrong = false) }
        }
    }

    private fun submitShown(shown: Shown, hint: CarHint, fittings: CarFittings, poseStack: PoseStack, collector: SubmitNodeCollector, view: CameraRenderState) {
        val camera = view.pos
        val body = shown.body
        val drawnCells = if (hint.showsTheCar) body.blocks.keys else shown.cellsInTheWay
        val ghosts = drawnCells.map { cell -> GhostBlock(body.fromFloor(cell), body.blocks.getValue(cell), isWrong = cell in shown.cellsInTheWay) } +
            shown.missingBogeys
        val floor = shown.pose.placeFromFloor().subtract(camera)
        poseStack.pushPose()
        poseStack.translate(floor.x, floor.y, floor.z)
        poseStack.rotate(Quaternionf(shown.pose.turned))
        GhostBlocks.submit(ghosts, poseStack, collector)
        fittings.submit(poseStack, collector, view)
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
