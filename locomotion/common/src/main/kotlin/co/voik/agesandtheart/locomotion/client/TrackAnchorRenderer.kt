package co.voik.agesandtheart.locomotion.client

import net.minecraft.world.level.block.entity.BlockEntity
import co.voik.agesandtheart.client.RendersBeyondItsBlock
import co.voik.agesandtheart.locomotion.DockBlock
import co.voik.agesandtheart.locomotion.DockPlan
import co.voik.agesandtheart.locomotion.DockPlans
import co.voik.agesandtheart.locomotion.HoldingDockBlock
import co.voik.agesandtheart.locomotion.DeckEnds
import co.voik.agesandtheart.locomotion.TrackItem
import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.LocomotionContent
import co.voik.agesandtheart.locomotion.TrackAnchorBlock
import co.voik.agesandtheart.locomotion.TrackView
import co.voik.agesandtheart.locomotion.TrackAnchorBlockEntity
import co.voik.agesandtheart.locomotion.body.BogeyBlock
import co.voik.agesandtheart.locomotion.body.BogeyItem
import co.voik.agesandtheart.locomotion.track.Axis
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.SpanFault
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import co.voik.agesandtheart.locomotion.track.TrackPoint
import co.voik.agesandtheart.locomotion.track.DeckShape
import co.voik.agesandtheart.locomotion.track.Turntable
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.block.MovingBlockRenderState
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState
import net.minecraft.client.renderer.feature.ModelFeatureRenderer
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import co.voik.agesandtheart.locomotion.ball.CatchConeBlock
import co.voik.agesandtheart.locomotion.ball.ConeMouth
import co.voik.agesandtheart.locomotion.ball.DismountStationBlock
import co.voik.agesandtheart.locomotion.ball.SwitchBlock
import co.voik.agesandtheart.locomotion.ball.SpinnerBlock
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.util.LightCoordsUtil
import net.minecraft.world.InteractionHand
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

class TrackAnchorRenderState : BlockEntityRenderState() {
    var spans: List<GhostSpan> = emptyList()
    var ghost: Ghost? = null
    var marker: TurningMarker? = null
    var origin: Vec3 = Vec3.ZERO

    /** Where it holds its track, from its block's corner, while the block is shown; null while it is not. */
    var shownHolding: Vec3? = null

    /** The way a dock's platform lies, while it is shown. */
    var platformSide: Direction? = null

    /** A dock's name, shown over it in the track view. */
    var dockName: Component? = null
    var dockNameAt: Vec3 = Vec3.ZERO

    /** Whether the track view is shown, with its arrows over one-way spans. */
    var isInTheTrackView: Boolean = false

    /** Whether the anchor is a holding dock, drawn in a texture of its own while it is shown. */
    var isAHoldingDock: Boolean = false
    var isASwitch: Boolean = false

    /** A turntable's deck, as it lies now, where the anchor is a turntable's pivot. */
    var deck: DeckShown? = null

    /** Where track may be attached to a turntable's deck, from its block's corner, to a player holding track; and the one aimed at. */
    var deckEnds: List<DeckEndShown> = emptyList()
    var supports: List<SupportShown> = emptyList()

    /** The housings of the boosters and detectors on its spans. */
    var housings: List<HousingShown> = emptyList()

    /** The gantry and arm of a dismount station, where the anchor is one. */
    var station: StationShown? = null

    /** The mouth of a catch cone, where the anchor is one. */
    var cone: ConeMouth? = null

    /** The blade and lever of a switch, where the anchor is one with its branches laid. */
    var switch: SwitchShown? = null
    var spinner: SpinnerShown? = null

    /** Where a dock's car still wants bogeys, from its block's corner, to a player who works anchors. */
    var bogeyGhosts: List<GhostBlock> = emptyList()

    /** The block of a car standing as blocks that the anchor carries in its cell, drawn as that block. */
    var carried: MovingBlockRenderState? = null

    /** What the carried block's own renderer draws, for one drawn by one, as a chest is. */
    var carriedByItsRenderer: BlockEntityRenderState? = null
}

/**
 * A turntable's deck lying at [angle] about [middle], world coordinates: its track, the textures of its platform, its pin
 * and its ring, and the height of what carries it, the ground under it or for one suspended the ceiling over it, where
 * there is one near.
 */
class DeckShown(
    val middle: Vec3,
    val angle: Double,
    val turntable: Turntable,
    val pieces: List<TrackPiece>,
    val platform: Identifier,
    val pin: Identifier,
    val ring: Identifier,
    val carriedFromY: Double?,
)

/** A turntable's deck end where track may be attached, from the anchor's corner, a short ghost of track leaving it, and whether it is aimed at. */
class DeckEndShown(val marker: AABB, val stub: List<TrackPiece>, val isAimedAt: Boolean)

/**
 * The spans an anchor begins, drawn with it, wherever they reach, and red where they cannot be ridden. The anchor itself is
 * only the clamp its spans draw, and its block and the transfers it begins are shown, with a rod to where it holds its
 * track, only to a player holding track, a transfer or an anchor. The anchor being laid from draws the ghost of what the next click would lay, and the anchor being
 * turned shows how it is aimed and rolled.
 */
class TrackAnchorRenderer(@Suppress("UNUSED_PARAMETER") context: BlockEntityRendererProvider.Context) :
    BlockEntityRenderer<TrackAnchorBlockEntity, TrackAnchorRenderState>, RendersBeyondItsBlock {

    /** Each span's pieces as last measured, when their light was read, and whether it can be ridden. */
    private class Measured(val pieces: List<TrackPiece>, val lightReadAt: Long, val isWrong: Boolean)

    private val measured = WeakHashMap<Track, Measured>()

    override fun createRenderState() = TrackAnchorRenderState()

    override fun extractRenderState(
        anchor: TrackAnchorBlockEntity,
        state: TrackAnchorRenderState,
        partialTicks: Float,
        cameraPosition: Vec3,
        breakProgress: ModelFeatureRenderer.CrumblingOverlay?,
    ) {
        super.extractRenderState(anchor, state, partialTicks, cameraPosition, breakProgress)
        val level = anchor.level ?: return
        state.origin = Vec3.atLowerCornerOf(anchor.blockPos)
        val lines = LinesSeen.linesIn(level)
        val player = Minecraft.getInstance().player
        val isShown = player?.let { TrackAnchorBlock.isShownTo(it, anchor.blockState, anchor.blockPos) } == true
        state.isInTheTrackView = player?.let(TrackView::isShownTo) == true
        val transfers = if (isShown) LinesSeen.transfersFrom(level, anchor.blockPos) else emptyList()
        val network = LinesSeen.networkIn(level)
        val spans = LinesSeen.spansFrom(level, anchor.blockPos).filterNot { (link, _) -> network.isASpoke(link) }
        fun riddenOn(link: Link) = lines.firstNotNullOfOrNull { line ->
            fun isOn(route: List<BlockPos>) = link.from.anchor in route && link.to.anchor in route
            line.knownMountings.firstOrNull { isOn(it.route) && it.mounting.gauge == link.gauge }
        }
        state.supports = spans.flatMap { (link, track) ->
            val gripping = network.supports.filterValues { it.spanned == link.spanned }
            RailSupportDrawing.shownOn(track, link.gauge, riddenOn(link)?.mounting?.hold, gripping, level)
        }
        state.housings = spans.flatMap { (link, track) -> BeneathTrackHousings.shownOn(link, track, network, level) }
        state.spans = spans.map { (link, track) ->
            val drawn = measuredOf(track, level)
            val ridden = riddenOn(link)
            val pieces = ridden?.takeIf { it.mounting.isBeside }?.let { TrackDrawing.facingACarBeside(drawn.pieces, it.mounting, it.besideFacing) } ?: drawn.pieces
            val oneWayToItsEnd = network.oneWayTowardOf(link)?.let { toward ->
                val towardPoint = network.pointOf(toward)
                pieces.last().at.distanceTo(towardPoint) < pieces.first().at.distanceTo(towardPoint)
            }
            GhostSpan(link.gauge, ridden?.mounting?.hold, pieces, TrackLook.of(isGhost = false, isWrong = drawn.isWrong), network.lookOf(link)?.let(BlockTextures::of), oneWayToItsEnd, TrackMining.stageOf(link, level))
        } + transfers.map { across ->
            GhostSpan(Gauge.ONE_RAIL, null, TrackDrawing.piecesOf(across, level), TrackLook.TRANSFER)
        }
        val isAStation = anchor.blockState.block is DismountStationBlock
        state.switch = if (anchor.blockState.block is SwitchBlock) SwitchDrawing.shownAt(anchor.blockPos, network, level, state.origin, state.lightCoords) else null
        state.spinner = if (anchor.blockState.block is SpinnerBlock) SpinnerDrawing.shownAt(anchor.blockPos, network, level, state.origin, partialTicks, state.lightCoords) else null
        state.station = if (isAStation) DismountStationDrawing.shownAt(anchor.blockPos, network, level, state.origin, partialTicks, state.lightCoords) else null
        state.cone = if (anchor.blockState.block is CatchConeBlock) ConeMouth.of(network, anchor.blockPos) else null
        state.shownHolding = if (isShown) LinesSeen.networkIn(level).pointOf(anchor.blockPos).subtract(state.origin) else null
        state.platformSide = if (isShown) DockBlock.exitSideOf(anchor.blockState) else null
        val isADockInTheView = state.isInTheTrackView && anchor.blockState.block is DockBlock
        state.dockName = if (isADockInTheView) network.stops[anchor.blockPos]?.name?.let(Component::literal) else null
        state.dockNameAt = network.pointOf(anchor.blockPos).subtract(state.origin).add(0.0, DOCK_NAME_ABOVE, 0.0)
        state.isAHoldingDock = anchor.blockState.block is HoldingDockBlock
        state.isASwitch = anchor.blockState.block is SwitchBlock
        state.carried = anchor.carried?.let { carriedBlock -> (level as? ClientLevel)?.let { carriedDrawn(anchor.blockPos, carriedBlock, it) } }
        state.carriedByItsRenderer = (level as? ClientLevel)?.let { DetachedBlockEntities.carriedBy(anchor, it) }
            ?.let { DetachedBlockEntities.extracted(it, state.lightCoords, partialTicks) }
        extractDeck(anchor.blockPos, state, level, LinesSeen.clock.timeAt(partialTicks))
        extractBogeyGhosts(anchor, state, isShown || isBuildingACar(), level)
        state.ghost = TrackLayingView.ghost?.takeIf { it.from == anchor.blockPos }
        val marker = TrackLayingView.turningMarker(level)
        val drawsTheMarker = marker != null && (marker.anchor == anchor.blockPos || state.ghost?.newAnchor == marker.anchor)
        state.marker = marker.takeIf { drawsTheMarker }
    }

    /** Each turntable's deck track, as last measured, the angle it was measured at, and the height of what carries it. */
    private class DeckMeasured(val angle: Double, val pieces: List<TrackPiece>, val lightReadAt: Long, val carriedFromY: Double?)

    private val decksMeasured = HashMap<BlockPos, DeckMeasured>()

    /** The deck of the turntable pivoting about [pivot], as it lies at [time], and where track may be attached to it. */
    private fun extractDeck(pivot: BlockPos, state: TrackAnchorRenderState, level: Level, time: Double) {
        val network = LinesSeen.networkIn(level)
        val turntable = network.turntableAt(pivot)
        state.deck = null
        state.deckEnds = emptyList()
        if (turntable == null) {
            decksMeasured.remove(pivot)
            val hasFreePlacesAbout = network.spinnerAt(pivot) != null || network.switchAt(pivot) != null
            if (hasFreePlacesAbout) state.deckEnds = deckEndsShownAt(pivot, network, state.origin, level)
            return
        }
        val middle = network.pointOf(pivot)
        val angle = DecksSeen.angleOf(pivot, turntable, level, time)
        val known = decksMeasured[pivot]
        val isFresh = known != null && known.angle == angle && level.gameTime - known.lightReadAt in 0..<LIGHT_KEPT_FOR
        val measured = if (known != null && isFresh) known else {
            val along = Vec3(cos(angle), 0.0, sin(angle))
            val reach = along.scale(turntable.reach)
            val track = Track(listOf(TrackPoint(middle.subtract(reach), along), TrackPoint(middle.add(reach), along)))
            val carriedFromY = if (known != null && known.lightReadAt == level.gameTime) known.carriedFromY else DeckShape.carriedFromYOf(pivot, turntable, level)
            DeckMeasured(angle, TrackDrawing.piecesOf(track, level), level.gameTime, carriedFromY).also { decksMeasured[pivot] = it }
        }
        state.deck = DeckShown(
            middle, angle, turntable, measured.pieces,
            BlockTextures.of(turntable.platform ?: Blocks.OAK_PLANKS),
            turntable.pin?.let(BlockTextures::of) ?: ANCHOR_TEXTURE,
            turntable.ring?.let(BlockTextures::of) ?: ANCHOR_TEXTURE,
            measured.carriedFromY,
        )
        state.deckEnds = deckEndsShownAt(pivot, network, state.origin, level)
    }

    /** Where track may be attached about [pivot], while the player holds track, each with a short stub of it leaving. */
    private fun deckEndsShownAt(pivot: BlockPos, network: TrackNetwork, origin: Vec3, level: Level): List<DeckEndShown> {
        val gauge = Minecraft.getInstance().player?.let { TrackItem.gaugeHeldBy(it) } ?: return emptyList()
        val aimed = TrackLayingView.aimedDeckEnd
        return DeckEnds.freeFor(network, gauge).filter { it.pivot == pivot }.map { end ->
            val outward = end.outward
            val stub = Track(listOf(TrackPoint(end.at, outward), TrackPoint(end.at.add(outward.scale(DECK_END_STUB)), outward)))
            DeckEndShown(end.marker.move(origin.reverse()), TrackDrawing.piecesOf(stub, level), isAimedAt = end == aimed)
        }
    }

    private fun isBuildingACar(): Boolean = Minecraft.getInstance().player?.let { player ->
        InteractionHand.entries.any { player.getItemInHand(it).item is BogeyItem }
    } == true

    /** The bogey a ghost on [gauge]'s track shows, as what would be put there. */
    private fun bogeyShownFor(gauge: Gauge): BogeyBlock? = LocomotionContent.bogeyFor(gauge)

    /** Each dock's plan for a car, as last worked out, and when. */
    private class Planned(val plan: DockPlan?, val at: Long)

    private val plans = HashMap<BlockPos, Planned>()

    private fun planOf(dock: BlockPos, level: Level): DockPlan? {
        val known = plans[dock]
        if (known != null && level.gameTime - known.at in 0..<PLAN_KEPT_FOR) return known.plan
        if (plans.size > PLANS_KEPT) plans.clear()
        val detected = CarDetections.at(level, dock)?.blocks.orEmpty()
        return DockPlans.of(dock, LinesSeen.networkIn(level), level, carCells = detected).also { plans[dock] = Planned(it, level.gameTime) }
    }

    /**
     * Where [isShown], the ghosts of the bogeys a dock's car still wants. With no bogey on its line yet, only the first
     * bogey's ghost, at the dock, while the player aims one at its track, since which side the car is built on is for that
     * bogey to say.
     */
    private fun extractBogeyGhosts(anchor: TrackAnchorBlockEntity, state: TrackAnchorRenderState, isShown: Boolean, level: Level) {
        val isADock = anchor.blockState.block is DockBlock
        state.bogeyGhosts = emptyList()
        if (!isADock || !isShown) return
        val plan = planOf(anchor.blockPos, level) ?: return
        if (!plan.hasABogey) {
            state.bogeyGhosts = firstBogeyAimedAt(anchor.blockPos, state, level)
            return
        }
        state.bogeyGhosts = plan.ghosts.flatMap { leg ->
            val bogey = bogeyShownFor(leg.gauge) ?: return@flatMap emptyList()
            leg.ghostOf(bogey).map { (cell, bogey) ->
                val isWrong = !level.getBlockState(cell).canBeReplaced()
                GhostBlock(Vec3.atLowerCornerOf(cell).subtract(state.origin), bogey, isWrong)
            }
        }
    }

    /** The ghost of the bogey the player aims at the track through the empty [dock], where it would go. */
    private fun firstBogeyAimedAt(dock: BlockPos, state: TrackAnchorRenderState, level: Level): List<GhostBlock> {
        val placing = BogeyAimSeen.placingIn(level)?.takeIf { it.emptyDock?.dock == dock } ?: return emptyList()
        return placing.states.map { (cell, bogey) ->
            GhostBlock(Vec3.atLowerCornerOf(cell).subtract(state.origin), bogey, !level.getBlockState(cell).canBeReplaced())
        }
    }

    private fun measuredOf(track: Track, level: Level): Measured {
        val known = measured[track]
        val isFresh = known != null && level.gameTime - known.lightReadAt in 0..<LIGHT_KEPT_FOR
        if (known != null && isFresh) return known
        val isWrong = known?.isWrong ?: SpanFault.of(track).isNotEmpty()
        return Measured(TrackDrawing.piecesOf(track, level), level.gameTime, isWrong).also { measured[track] = it }
    }

    /** [carried] drawn in the anchor's cell at [position], lit and tinted as a block there is. */
    private fun carriedDrawn(position: BlockPos, carried: BlockState, level: ClientLevel): MovingBlockRenderState = MovingBlockRenderState().apply {
        blockPos = position
        randomSeedPos = position
        blockState = carried
        biome = level.getBiome(position)
        cardinalLighting = level.cardinalLighting()
        lightEngine = level.lightEngine
    }

    override fun submit(state: TrackAnchorRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        state.carried?.let { collector.submitMovingBlock(poseStack, it, NO_OUTLINE) }
        state.carriedByItsRenderer?.let { DetachedBlockEntities.submit(it, poseStack, collector, camera) }
        for (span in state.spans) {
            TrackDrawing.submit(span.pieces, span.gauge, span.hold, state.origin, poseStack, collector, span.look, span.texture)
            span.crackedTo?.let { TrackDrawing.submitCracks(span.pieces, span.gauge, span.hold, it, state.origin, poseStack, collector) }
            val oneWayToItsEnd = span.oneWayToItsEnd ?: continue
            TrackDrawing.submitOneWayMarks(span.pieces, span.gauge, span.hold, oneWayToItsEnd, state.origin, poseStack, collector)
            if (state.isInTheTrackView) TrackDrawing.submitOneWayArrows(span.pieces, oneWayToItsEnd, state.origin, poseStack, collector)
        }
        state.dockName?.let { collector.submitNameTag(poseStack, state.dockNameAt, 0, it, true, LightCoordsUtil.FULL_BRIGHT, camera) }
        RailSupportDrawing.submit(state.supports, state.origin, poseStack, collector)
        BeneathTrackHousings.submit(state.housings, state.origin, poseStack, collector)
        state.station?.let { DismountStationDrawing.submit(it, poseStack, collector) }
        state.cone?.let { CatchConeDrawing.submit(it, state.origin, state.lightCoords, poseStack, collector) }
        state.switch?.let { SwitchDrawing.submit(it, poseStack, collector) }
        state.spinner?.let { SpinnerDrawing.submit(it, poseStack, collector) }
        state.shownHolding?.let { submitBlock(it, state.platformSide, state.isAHoldingDock, state.isASwitch, state.lightCoords, poseStack, collector) }
        state.deck?.let { submitDeck(it, state.origin, state.lightCoords, poseStack, collector) }
        for (end in state.deckEnds) submitDeckEnd(end, state.origin, poseStack, collector)
        state.ghost?.let { submitGhost(it, state.origin, poseStack, collector) }
        state.marker?.let { submitMarker(it, state.origin, poseStack, collector) }
        if (state.bogeyGhosts.isNotEmpty()) GhostBlocks.submit(state.bogeyGhosts, poseStack, collector)
    }

    /** The anchor's block, a holding dock's in its own texture, a tongue toward a dock's platform, and a rod from it to where it holds its track. */
    private fun submitBlock(
        holding: Vec3,
        platformSide: Direction?,
        isAHoldingDock: Boolean,
        isASwitch: Boolean,
        light: Int,
        poseStack: PoseStack,
        collector: SubmitNodeCollector,
    ) {
        val middle = Vec3(0.5, 0.5, 0.5)
        val texture = when {
            isASwitch -> SWITCH_TEXTURE
            isAHoldingDock -> HOLDING_DOCK_TEXTURE
            else -> ANCHOR_TEXTURE
        }
        val body = if (isASwitch) AABB(middle, middle).inflate(SWITCH_HALF_WIDE, SWITCH_HALF_HIGH, SWITCH_HALF_WIDE) else AABB(middle, middle).inflate(ANCHOR_HALF)
        collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(texture)) { pose, buffer ->
            Boxes.box(pose, buffer, light, body)
            platformSide?.let { side ->
                val tongueEnd = middle.add(side.unitVec3.scale(TONGUE_REACH))
                Boxes.box(pose, buffer, light, AABB(middle, tongueEnd).inflate(TONGUE_HALF))
            }
            val isMoved = holding.distanceToSqr(middle) > NOT_MOVED
            val isUpright = abs(holding.subtract(middle).normalize().y) > NEARLY_UPRIGHT
            val side = if (isUpright) NORTH else UPRIGHT
            if (isMoved) Boxes.beam(pose, buffer, middle, holding, side, HOLDING_ROD_THICKNESS, light, light, Boxes.WHITE)
        }
    }

    /**
     * A turntable's deck: its track, and the bridge that carries it, under the rails or for one suspended over them, boarded in
     * its platform's block a cell at a time so the texture tiles, on two iron girders. It turns on a post at the pivot (its
     * pin), down to the ground or up to the ceiling, and a truck at each end of the deck runs on a ring rail there, the pin
     * and the ring in their own looks. Where nothing is near to carry it, the post and the ring stand a short way off. Lit as
     * its pivot is.
     */
    private fun submitDeck(deck: DeckShown, origin: Vec3, light: Int, poseStack: PoseStack, collector: SubmitNodeCollector) {
        TrackDrawing.submit(deck.pieces, deck.turntable.gauge, null, origin, poseStack, collector, TrackLook.LAID)
        val middle = deck.middle.subtract(origin)
        val along = Vec3(cos(deck.angle), 0.0, sin(deck.angle))
        val across = Vec3(-along.z, 0.0, along.x)
        val reach = deck.turntable.reach
        val shape = DeckShape(deck.turntable, middle.y, deck.carriedFromY?.minus(origin.y))
        val width = shape.width
        val isSuspended = deck.turntable.isSuspended
        val outward = shape.outward
        val boardsNear = shape.boardsNear
        val boardsFar = shape.boardsFar
        val girderMiddle = shape.girderMiddle
        val girdersFar = shape.girdersFar
        val carriedFrom = shape.carriedFrom
        fun at(alongBy: Double, acrossBy: Double, y: Double): Vec3 {
            val flat = middle.add(along.scale(alongBy)).add(across.scale(acrossBy))
            return Vec3(flat.x, y, flat.z)
        }
        collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(deck.platform)) { pose, buffer ->
            var near = -reach
            while (near < reach) {
                val far = minOf(near + 1.0, reach)
                var left = -width / 2
                while (left < width / 2) {
                    val right = minOf(left + 1.0, width / 2)
                    val corners = listOf(minOf(boardsNear, boardsFar), maxOf(boardsNear, boardsFar)).flatMap { y ->
                        listOf(at(near, left, y), at(near, right, y), at(far, right, y), at(far, left, y))
                    }
                    Boxes.solid(pose, buffer, light, light, corners)
                    left = right
                }
                near = far
            }
        }
        val ringY = shape.ringY
        val sides = maxOf(RING_FEWEST_SIDES, ceil(2 * Math.PI * reach / RING_SIDE_LENGTH).toInt())
        val rim = (0..sides).map { side ->
            val angle = side * 2 * Math.PI / sides
            Vec3(middle.x + cos(angle) * reach, ringY, middle.z + sin(angle) * reach)
        }
        val girderAcross = width / 2 - GIRDER_THICKNESS / 2
        collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(deck.pin)) { pose, buffer ->
            Boxes.beam(pose, buffer, at(0.0, 0.0, girdersFar), at(0.0, 0.0, carriedFrom), along, POST_THICKNESS, light, light)
        }
        collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(deck.ring)) { pose, buffer ->
            for ((from, to) in rim.zipWithNext()) Boxes.beam(pose, buffer, from, to, UPRIGHT, RING_THICKNESS, light, light)
        }
        collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(ANCHOR_TEXTURE)) { pose, buffer ->
            for (side in listOf(-girderAcross, girderAcross)) {
                Boxes.beam(pose, buffer, at(-reach, side, girderMiddle), at(reach, side, girderMiddle), UPRIGHT, GIRDER_THICKNESS, light, light)
            }
            for (end in listOf(-reach, reach)) {
                val wheelsAt = ringY - outward * (RING_THICKNESS / 2 + TRUCK_THICKNESS / 2)
                Boxes.beam(pose, buffer, at(end, 0.0, girdersFar), at(end, 0.0, wheelsAt), along, TRUCK_LEG_THICKNESS, light, light)
                Boxes.beam(pose, buffer, at(end, -TRUCK_HALF_LENGTH, wheelsAt), at(end, TRUCK_HALF_LENGTH, wheelsAt), UPRIGHT, TRUCK_THICKNESS, light, light)
            }
            if (isSuspended) submitHangers(deck, ::at, middle.y, boardsNear, pose, buffer, light)
        }
    }

    /** Rods from a suspended deck's boards down to each of its rails, every few blocks along. */
    private fun submitHangers(
        deck: DeckShown,
        at: (Double, Double, Double) -> Vec3,
        railsY: Double,
        boardsBottom: Double,
        pose: PoseStack.Pose,
        buffer: VertexConsumer,
        light: Int,
    ) {
        val reach = deck.turntable.reach
        val count = maxOf(1, floor(2 * reach / HANGER_EVERY).toInt())
        for (index in 0..count) {
            val alongBy = -reach + index * (2 * reach / count)
            for (rail in deck.turntable.gauge.across) {
                Boxes.beam(pose, buffer, at(alongBy, rail, railsY), at(alongBy, rail, boardsBottom), Vec3(1.0, 0.0, 0.0), HANGER_THICKNESS, light, light)
            }
        }
    }

    /** Where track may be attached to a deck: a ghost of the anchor and a little track leaving it, the one aimed at solid. */
    private fun submitDeckEnd(end: DeckEndShown, origin: Vec3, poseStack: PoseStack, collector: SubmitNodeCollector) {
        val look = if (end.isAimedAt) TrackLook.LAID else TrackLook.GHOST
        TrackDrawing.submit(end.stub, Gauge.ONE_RAIL, null, origin, poseStack, collector, TrackLook.GHOST)
        collector.submitCustomGeometry(poseStack, TrackDrawing.renderTypeFor(look)) { pose, buffer ->
            Boxes.box(pose, buffer, LightCoordsUtil.FULL_BRIGHT, end.marker, look.colour)
        }
    }

    override fun shouldRenderOffScreen(): Boolean = true

    override fun getViewDistance(): Int = VIEW_DISTANCE

    /** Its spans may run anywhere about it, so it is drawn wherever it is near enough to be. */
    override fun renderBounds(blockEntity: BlockEntity): AABB = AABB(blockEntity.blockPos).inflate(VIEW_DISTANCE.toDouble())

    companion object {
        internal fun submitGhost(ghost: Ghost, origin: Vec3, poseStack: PoseStack, collector: SubmitNodeCollector) {
            for (span in ghost.spans) TrackDrawing.submit(span.pieces, span.gauge, span.hold, origin, poseStack, collector, span.look)
            val look = TrackLook.of(isGhost = true, isWrong = ghost.isWrong)
            collector.submitCustomGeometry(poseStack, TrackDrawing.renderTypeFor(look)) { pose, buffer ->
                for (newAnchor in listOfNotNull(ghost.newAnchor) + ghost.alsoPlaced) {
                    val box = AABB(newAnchor).move(origin.reverse()).deflate(ANCHOR_INSET)
                    Boxes.box(pose, buffer, LightCoordsUtil.FULL_BRIGHT, box, look.colour)
                }
                for (corners in ghost.blockedCars) {
                    Boxes.solid(pose, buffer, LightCoordsUtil.FULL_BRIGHT, LightCoordsUtil.FULL_BRIGHT, corners.map { it.subtract(origin) }, TrackLook.GHOST_WRONG.colour)
                }
            }
        }

        /** A rod along the way the anchor is aimed, and a bar across it as it is rolled; the one the keys turn drawn bright. */
        internal fun submitMarker(marker: TurningMarker, origin: Vec3, poseStack: PoseStack, collector: SubmitNodeCollector) {
            val centre = marker.at.subtract(origin)
            val aim = marker.aim
            val levelRight = (if (abs(aim.y) > NEARLY_UPRIGHT) NORTH else aim.cross(UPRIGHT)).normalize()
            val levelUp = levelRight.cross(aim)
            val right = levelRight.scale(cos(marker.roll)).subtract(levelUp.scale(sin(marker.roll)))
            val isAiming = marker.axis == Axis.YAW || marker.axis == Axis.PITCH
            val light = LightCoordsUtil.FULL_BRIGHT
            collector.submitCustomGeometry(poseStack, TrackDrawing.renderTypeFor(TrackLook.LAID)) { pose, buffer ->
                val aimColour = if (isAiming) AIM_TURNED else AIM_RESTING
                val rollColour = if (marker.axis == Axis.ROLL) ROLL_TURNED else ROLL_RESTING
                Boxes.beam(pose, buffer, centre.subtract(aim.scale(ROD_BEHIND)), centre.add(aim.scale(ROD_AHEAD)), right, ROD_THICKNESS, light, light, aimColour)
                Boxes.beam(pose, buffer, centre.subtract(right.scale(BAR_HALF)), centre.add(right.scale(BAR_HALF)), aim, BAR_THICKNESS, light, light, rollColour)
            }
            TurningCompass.submit(marker, origin, poseStack, collector)
        }

        private const val LIGHT_KEPT_FOR = 20L

        /** How far over where a dock holds its track its name is shown in the track view. */
        private const val DOCK_NAME_ABOVE = 1.2

        private val ANCHOR_TEXTURE: Identifier = Identifier.withDefaultNamespace("textures/block/iron_block.png")
        private val HOLDING_DOCK_TEXTURE: Identifier = Identifier.withDefaultNamespace("textures/block/copper_block.png")

        /** A switch's own block, a flat plate of chiseled copper, so it is never taken for an anchor or a snap point. */
        private val SWITCH_TEXTURE: Identifier = Identifier.withDefaultNamespace("textures/block/chiseled_copper.png")
        private const val SWITCH_HALF_WIDE = 0.4
        private const val SWITCH_HALF_HIGH = 0.12
        private const val ANCHOR_HALF = 3.0 / 16

        /** Nothing here is outlined. */
        private const val NO_OUTLINE = 0
        private const val TONGUE_REACH = 0.45
        private const val TONGUE_HALF = 1.5 / 16

        /** A turntable's end trucks: how thick their legs and wheels and how long; and how often a suspended one's rails hang from it. */
        private const val TRUCK_LEG_THICKNESS = 0.15
        private const val TRUCK_THICKNESS = 0.2
        private const val TRUCK_HALF_LENGTH = 0.4
        private const val HANGER_EVERY = 2.0
        private const val HANGER_THICKNESS = 0.05
        private const val GIRDER_THICKNESS = DeckShape.GIRDER_THICKNESS
        private const val POST_THICKNESS = DeckShape.POST_THICKNESS
        private const val RING_THICKNESS = DeckShape.RING_THICKNESS

        /** A turntable's ring rail: its fewest sides and their longest. */
        private const val RING_FEWEST_SIDES = 24
        private const val RING_SIDE_LENGTH = 1.0

        private const val DECK_END_STUB = 1.5
        private const val NOT_MOVED = 1.0e-6
        private const val HOLDING_ROD_THICKNESS = 0.05

        /** As far off as a car on the track is seen. */
        private const val VIEW_DISTANCE = 512

        private const val ANCHOR_INSET = 5.0 / 16
        private const val ROD_BEHIND = 0.3
        private const val ROD_AHEAD = 1.4
        private const val ROD_THICKNESS = 0.08
        private const val BAR_HALF = 0.7
        private const val BAR_THICKNESS = 0.06
        private const val NEARLY_UPRIGHT = 0.999

        private val AIM_TURNED = 0xFFFFD24A.toInt()
        private val AIM_RESTING = 0xFF8A7430.toInt()
        private val ROLL_TURNED = 0xFF4AD8FF.toInt()
        private val ROLL_RESTING = 0xFF2E7588.toInt()

        private val UPRIGHT = Vec3(0.0, 1.0, 0.0)
        private val NORTH = Vec3(0.0, 0.0, -1.0)
        private val SOUTH = Vec3(0.0, 0.0, 1.0)
        private val EAST = Vec3(1.0, 0.0, 0.0)

        private const val PLAN_KEPT_FOR = 5L
        private const val PLANS_KEPT = 64
    }
}
