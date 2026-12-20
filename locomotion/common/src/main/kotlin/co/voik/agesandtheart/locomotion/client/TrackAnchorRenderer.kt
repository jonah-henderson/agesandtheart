package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.DockBlock
import co.voik.agesandtheart.locomotion.DockPlan
import co.voik.agesandtheart.locomotion.DockPlans
import co.voik.agesandtheart.locomotion.HubBlock
import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.LocomotionContent
import co.voik.agesandtheart.locomotion.TrackAnchorBlock
import co.voik.agesandtheart.locomotion.TrackAnchorBlockEntity
import co.voik.agesandtheart.locomotion.body.BogeyBlock
import co.voik.agesandtheart.locomotion.body.BogeyItem
import co.voik.agesandtheart.locomotion.track.Axis
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.SpanFault
import co.voik.agesandtheart.locomotion.track.Track
import com.mojang.blaze3d.vertex.PoseStack
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState
import net.minecraft.client.renderer.feature.ModelFeatureRenderer
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.resources.Identifier
import net.minecraft.util.LightCoordsUtil
import net.minecraft.world.InteractionHand
import net.minecraft.world.level.Level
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
    var isAHub: Boolean = false
    var turntableAt: Vec3? = null

    /** A dock's buildable area, from its block's corner, while its screen says to show it. */
    var carBox: AABB? = null

    /** Where a dock's car still wants bogeys, from its block's corner, to a player who works anchors. */
    var bogeyGhosts: List<GhostBlock> = emptyList()
}

/**
 * The spans an anchor begins, drawn with it, wherever they reach, and red where they cannot be ridden. The anchor itself is
 * only the clamp its spans draw, and its block and the transfers it begins are shown, with a rod to where it holds its
 * track, only to a player holding track, a transfer or an anchor. The anchor being laid from draws the ghost of what the next click would lay, and the anchor being
 * turned shows how it is aimed and rolled.
 */
class TrackAnchorRenderer(@Suppress("UNUSED_PARAMETER") context: BlockEntityRendererProvider.Context) :
    BlockEntityRenderer<TrackAnchorBlockEntity, TrackAnchorRenderState> {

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
        val isShown = Minecraft.getInstance().player?.let { TrackAnchorBlock.isShownTo(it, anchor.blockState) } == true
        val transfers = if (isShown) LinesSeen.transfersFrom(level, anchor.blockPos) else emptyList()
        state.spans = LinesSeen.spansFrom(level, anchor.blockPos).map { (link, track) ->
            val drawn = measuredOf(track, level)
            fun isOn(route: List<BlockPos>) = link.from.anchor in route && link.to.anchor in route
            val ridden = lines.firstNotNullOfOrNull { line -> line.knownMountings.firstOrNull { isOn(it.route) && it.mounting.gauge == link.gauge } }
            GhostSpan(link.gauge, ridden?.mounting?.hold, drawn.pieces, TrackLook.of(isGhost = false, isWrong = drawn.isWrong))
        } + transfers.map { across ->
            GhostSpan(Gauge.ONE_RAIL, null, TrackDrawing.piecesOf(across, level), TrackLook.of(isGhost = false, isWrong = false))
        }
        state.shownHolding = if (isShown) LinesSeen.networkIn(level).pointOf(anchor.blockPos).subtract(state.origin) else null
        state.platformSide = if (isShown) DockBlock.exitSideOf(anchor.blockState) else null
        state.isAHub = anchor.blockState.block is HubBlock
        val network = LinesSeen.networkIn(level)
        state.turntableAt = if (network.hasATurntable(anchor.blockPos)) network.pointOf(anchor.blockPos).subtract(state.origin) else null
        extractCarBox(anchor, state, isShown || isBuildingACar(), level)
        state.ghost = TrackLayingView.ghost?.takeIf { it.from == anchor.blockPos }
        val marker = TrackLayingView.turningMarker(level)
        val drawsTheMarker = marker != null && (marker.anchor == anchor.blockPos || state.ghost?.newAnchor == marker.anchor)
        state.marker = marker.takeIf { drawsTheMarker }
    }

    private fun isBuildingACar(): Boolean = Minecraft.getInstance().player?.let { player ->
        InteractionHand.entries.any { player.getItemInHand(it).item is BogeyItem }
    } == true

    /** The bogey the player holds, where it is for [gauge], so a ghost looks like what would be put there; or else the plain one. */
    private fun bogeyShownFor(gauge: Gauge): BogeyBlock {
        val player = Minecraft.getInstance().player
        val held = InteractionHand.entries.mapNotNull { hand -> ((player?.getItemInHand(hand)?.item as? BogeyItem)?.block as? BogeyBlock) }
        return held.firstOrNull { it.gauge == gauge } ?: LocomotionContent.bogeyFor(gauge)
    }

    /** Each dock's plan for a car, as last worked out, and when. */
    private class Planned(val plan: DockPlan?, val at: Long)

    private val plans = HashMap<BlockPos, Planned>()

    private fun planOf(dock: BlockPos, level: Level): DockPlan? {
        val known = plans[dock]
        if (known != null && level.gameTime - known.at in 0..<PLAN_KEPT_FOR) return known.plan
        if (plans.size > PLANS_KEPT) plans.clear()
        return DockPlans.of(dock, LinesSeen.networkIn(level), level).also { plans[dock] = Planned(it, level.gameTime) }
    }

    /**
     * A dock's buildable area, on the side of its track it lies, while its screen says to show it; and where [isShown], the
     * ghosts of the bogeys its car still wants. With no bogey in the area, only the first bogey's ghost, at the dock, while
     * the player aims one at its track, since which side the area lies is for that bogey to say.
     */
    private fun extractCarBox(anchor: TrackAnchorBlockEntity, state: TrackAnchorRenderState, isShown: Boolean, level: Level) {
        val isADock = anchor.blockState.block is DockBlock
        state.carBox = null
        state.bogeyGhosts = emptyList()
        if (!isADock) return
        val plan = planOf(anchor.blockPos, level) ?: return
        val blocks = plan.worldBox
        if (CarDetections.showsAreaAt(level, anchor.blockPos)) state.carBox = AABB.of(blocks).move(state.origin.reverse()).inflate(CAR_BOX_OUTSIDE)
        if (!isShown) return
        if (!plan.hasABogey) {
            state.bogeyGhosts = firstBogeyAimedAt(anchor.blockPos, state, level)
            return
        }
        state.bogeyGhosts = plan.ghosts.flatMap { leg ->
            leg.ghostOf(bogeyShownFor(leg.gauge)).map { (cell, bogey) ->
                val isWrong = !blocks.isInside(cell) || !level.getBlockState(cell).canBeReplaced()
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

    override fun submit(state: TrackAnchorRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        for (span in state.spans) TrackDrawing.submit(span.pieces, span.gauge, span.hold, state.origin, poseStack, collector, span.look)
        state.shownHolding?.let { submitBlock(it, state.platformSide, state.isAHub, state.lightCoords, poseStack, collector) }
        state.turntableAt?.let { submitTurntable(it, state.lightCoords, poseStack, collector) }
        state.ghost?.let { submitGhost(it, state.origin, poseStack, collector) }
        state.marker?.let { submitMarker(it, state.origin, poseStack, collector) }
        state.carBox?.let { submitCarBox(it, poseStack, collector) }
        if (state.bogeyGhosts.isNotEmpty()) GhostBlocks.submit(state.bogeyGhosts, poseStack, collector)
    }

    /** The edges of a dock's buildable area. */
    private fun submitCarBox(box: AABB, poseStack: PoseStack, collector: SubmitNodeCollector) {
        val look = TrackLook.of(isGhost = true, isWrong = false)
        val light = LightCoordsUtil.FULL_BRIGHT
        val xs = listOf(box.minX, box.maxX)
        val ys = listOf(box.minY, box.maxY)
        val zs = listOf(box.minZ, box.maxZ)
        collector.submitCustomGeometry(poseStack, TrackDrawing.renderTypeFor(look)) { pose, buffer ->
            fun edge(from: Vec3, to: Vec3, right: Vec3) = Boxes.beam(pose, buffer, from, to, right, CAR_BOX_EDGE, light, light, look.colour)
            for (y in ys) for (z in zs) edge(Vec3(box.minX, y, z), Vec3(box.maxX, y, z), SOUTH)
            for (x in xs) for (z in zs) edge(Vec3(x, box.minY, z), Vec3(x, box.maxY, z), EAST)
            for (x in xs) for (y in ys) edge(Vec3(x, y, box.minZ), Vec3(x, y, box.maxZ), EAST)
        }
    }

    /** The anchor's block, a tongue toward a dock's platform, and a rod from it to where it holds its track. */
    private fun submitBlock(holding: Vec3, platformSide: Direction?, isAHub: Boolean, light: Int, poseStack: PoseStack, collector: SubmitNodeCollector) {
        val middle = Vec3(0.5, 0.5, 0.5)
        collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(ANCHOR_TEXTURE)) { pose, buffer ->
            Boxes.box(pose, buffer, light, AABB(middle, middle).inflate(ANCHOR_HALF))
            if (isAHub) {
                for (way in Direction.Plane.HORIZONTAL) Boxes.box(pose, buffer, light, AABB(middle, middle.add(way.unitVec3.scale(TONGUE_REACH))).inflate(TONGUE_HALF))
            }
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

    /** A hub's turntable: a level ring about where it holds its track, standing in until the model pass. */
    private fun submitTurntable(middle: Vec3, light: Int, poseStack: PoseStack, collector: SubmitNodeCollector) {
        val corners = (0..TURNTABLE_SIDES).map { side ->
            val angle = side * 2 * Math.PI / TURNTABLE_SIDES
            middle.add(Math.cos(angle) * TURNTABLE_RADIUS, 0.0, Math.sin(angle) * TURNTABLE_RADIUS)
        }
        collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(ANCHOR_TEXTURE)) { pose, buffer ->
            for ((from, to) in corners.zipWithNext()) Boxes.beam(pose, buffer, from, to, UPRIGHT, TURNTABLE_RIM, light, light)
        }
    }

    override fun shouldRenderOffScreen(): Boolean = true

    override fun getViewDistance(): Int = VIEW_DISTANCE

    companion object {
        internal fun submitGhost(ghost: Ghost, origin: Vec3, poseStack: PoseStack, collector: SubmitNodeCollector) {
            for (span in ghost.spans) TrackDrawing.submit(span.pieces, span.gauge, span.hold, origin, poseStack, collector, span.look)
            val look = TrackLook.of(isGhost = true, isWrong = ghost.isWrong)
            collector.submitCustomGeometry(poseStack, TrackDrawing.renderTypeFor(look)) { pose, buffer ->
                ghost.newAnchor?.let { newAnchor ->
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
        }

        private const val LIGHT_KEPT_FOR = 20L

        private val ANCHOR_TEXTURE: Identifier = Identifier.withDefaultNamespace("textures/block/iron_block.png")
        private const val ANCHOR_HALF = 3.0 / 16
        private const val TONGUE_REACH = 0.45
        private const val TONGUE_HALF = 1.5 / 16

        /** The turntable's ring: how far out from the hub, how many sides, and how thick its rim is. */
        private const val TURNTABLE_RADIUS = 1.5
        private const val TURNTABLE_SIDES = 16
        private const val TURNTABLE_RIM = 2.0 / 16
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

        private const val CAR_BOX_OUTSIDE = 0.02
        private const val CAR_BOX_EDGE = 0.05
        private const val PLAN_KEPT_FOR = 5L
        private const val PLANS_KEPT = 64
    }
}
