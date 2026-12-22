package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.RailSupportBlock
import co.voik.agesandtheart.locomotion.RailSupportItem
import co.voik.agesandtheart.locomotion.SupportPlacing
import co.voik.agesandtheart.locomotion.body.Aim
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Hold
import co.voik.agesandtheart.locomotion.track.RailSupport
import co.voik.agesandtheart.locomotion.track.RailSupports
import co.voik.agesandtheart.locomotion.track.SupportPlace
import co.voik.agesandtheart.locomotion.track.Track
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.core.BlockPos
import net.minecraft.resources.Identifier
import net.minecraft.util.LightCoordsUtil
import net.minecraft.world.InteractionHand
import net.minecraft.world.level.Level
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import java.util.WeakHashMap

/** A solid of eight corners, as [Boxes.solid] takes them. */
class SupportPart(val corners: List<Vec3>)

/** A support's bracket and spars as they are drawn, in the world, in [texture], and the light in its cell. */
class SupportShown(val parts: List<SupportPart>, val light: Int, val texture: Identifier)

/**
 * A support's bracket round each rail of its span, closing round the half toward the support, and a spar from its cap to
 * each bracket, drawn with the span in iron; or, where it has a look set by hand, in that look, its squared part with them.
 */
object RailSupportDrawing {
    private const val BRACKET_LENGTH = 0.3
    private const val BRACKET_THICKNESS = 0.04
    private const val SPAR_THICKNESS = 0.08
    private const val TOO_SHORT_FOR_A_SPAR = 1.0 / 16

    private val TEXTURE: Identifier = Identifier.withDefaultNamespace("textures/block/iron_block.png")

    private val placesMade = WeakHashMap<Track, List<SupportPlace>>()

    /** The supports [supports] gripping [track], laid at [gauge] and ridden by a car held as [hold] if any is. */
    fun shownOn(track: Track, gauge: Gauge, hold: Hold?, supports: Map<BlockPos, RailSupport>, level: Level): List<SupportShown> {
        if (supports.isEmpty()) return emptyList()
        val places = placesMade.getOrPut(track) { RailSupports.placesAlong(track, RailSupports.gripsOn(gauge)) }
        return supports.mapNotNull { (cell, support) ->
            places.firstOrNull { it.cell == cell && it.grip == support.grip }?.let { shownAt(it, support, track, gauge, hold, level) }
        }
    }

    /** The squared part of the support in [cell], as its block's shape stands, where it has a look and its model draws nothing. */
    private fun squaredPartOf(cell: BlockPos, level: Level): List<SupportPart> {
        val state = level.getBlockState(cell)
        if (state.block !is RailSupportBlock) return emptyList()
        return state.getShape(level, cell).toAabbs().map { box ->
            val moved = box.move(cell)
            val bottom = listOf(Vec3(moved.minX, moved.minY, moved.minZ), Vec3(moved.maxX, moved.minY, moved.minZ), Vec3(moved.maxX, moved.minY, moved.maxZ), Vec3(moved.minX, moved.minY, moved.maxZ))
            SupportPart(bottom + bottom.map { Vec3(it.x, moved.maxY, it.z) })
        }
    }

    private fun shownAt(place: SupportPlace, support: RailSupport, track: Track, gauge: Gauge, hold: Hold?, level: Level): SupportShown {
        val piece = TrackDrawing.pieceAt(track, place.along, level)
        val toward = piece.up.cross(piece.right).normalize()
        val capFace = RailSupportBlock.capFaceOf(place.cell, place.grip)
        val drop = TrackDrawing.railDropOf(gauge, hold)
        val halfRail = gauge.thickness / 2
        val gripped = if (gauge.isGravity) gauge.rails.filter { it.up < Gauge.BALL_DIAMETER / 2 } else gauge.rails
        val parts = gripped.flatMap { rail ->
            val railMiddle = piece.at.add(piece.right.scale(rail.across)).subtract(piece.up.scale(drop - rail.up))
            val towardTheSupport = if (piece.up.dot(capFace.subtract(railMiddle)) < 0) piece.up.reverse() else piece.up
            val plateMiddle = railMiddle.add(towardTheSupport.scale(halfRail + BRACKET_THICKNESS / 2))
            val plate = slab(plateMiddle, toward, piece.right, towardTheSupport, BRACKET_LENGTH / 2, halfRail + BRACKET_THICKNESS, BRACKET_THICKNESS / 2)
            val cheekDepth = halfRail + BRACKET_THICKNESS
            val cheeks = listOf(-1.0, 1.0).map { side ->
                val cheekMiddle = railMiddle.add(piece.right.scale(side * (halfRail + BRACKET_THICKNESS / 2))).add(towardTheSupport.scale(cheekDepth / 2))
                slab(cheekMiddle, toward, piece.right, towardTheSupport, BRACKET_LENGTH / 2, BRACKET_THICKNESS / 2, cheekDepth / 2)
            }
            val bracketFoot = railMiddle.add(towardTheSupport.scale(halfRail + BRACKET_THICKNESS))
            listOf(plate) + cheeks + listOfNotNull(spar(capFace, bracketFoot, piece.right))
        }
        val look = support.look
        val squaredPart = if (look != null) squaredPartOf(place.cell, level) else emptyList()
        val texture = look?.let(BlockTextures::of) ?: TEXTURE
        return SupportShown(squaredPart + parts, LightCoordsUtil.getLightCoords(level, place.cell), texture)
    }

    private fun spar(from: Vec3, to: Vec3, right: Vec3): SupportPart? {
        val length = to.distanceTo(from)
        if (length < TOO_SHORT_FOR_A_SPAR) return null
        val along = to.subtract(from).normalize()
        val across = Track.perpendicularTo(along, right)
        val rise = across.cross(along)
        return slab(from.add(to).scale(0.5), along, across, rise, length / 2, SPAR_THICKNESS / 2, SPAR_THICKNESS / 2)
    }

    /** A box about [middle], reaching [halfAlong] along [along], [halfAcross] along [across] and [halfUp] along [up]. */
    private fun slab(middle: Vec3, along: Vec3, across: Vec3, up: Vec3, halfAlong: Double, halfAcross: Double, halfUp: Double): SupportPart {
        fun corner(alongBy: Double, acrossBy: Double, upBy: Double) =
            middle.add(along.scale(alongBy * halfAlong)).add(across.scale(acrossBy * halfAcross)).add(up.scale(upBy * halfUp))
        val bottom = listOf(corner(-1.0, -1.0, -1.0), corner(-1.0, 1.0, -1.0), corner(1.0, 1.0, -1.0), corner(1.0, -1.0, -1.0))
        val top = listOf(corner(-1.0, -1.0, 1.0), corner(-1.0, 1.0, 1.0), corner(1.0, 1.0, 1.0), corner(1.0, -1.0, 1.0))
        return SupportPart(bottom + top)
    }

    fun submit(supports: List<SupportShown>, origin: Vec3, poseStack: PoseStack, collector: SubmitNodeCollector) {
        for ((texture, inIt) in supports.groupBy { it.texture }) {
            collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(texture)) { pose, buffer ->
                for (support in inIt) {
                    for (part in support.parts) Boxes.solid(pose, buffer, support.light, support.light, part.corners.map { it.subtract(origin) })
                }
            }
        }
    }
}

/** Where a rail support could go while a player holds one, a ghost of its cap in each free place, the one aimed at solid. */
object RailSupportGhosts {
    private var workedOutAt = Long.MIN_VALUE
    private var shown: Pair<List<SupportPlacing.Free>, SupportPlacing.Free?> = emptyList<SupportPlacing.Free>() to null

    private fun workedOut(level: Level): Pair<List<SupportPlacing.Free>, SupportPlacing.Free?> {
        if (level.gameTime == workedOutAt) return shown
        workedOutAt = level.gameTime
        val minecraft = Minecraft.getInstance()
        val player = minecraft.player
        val isHoldingOne = player != null && InteractionHand.entries.any { player.getItemInHand(it).item is RailSupportItem }
        shown = if (player == null || !isHoldingOne) emptyList<SupportPlacing.Free>() to null else {
            val aim = Aim.of(player)
            val free = SupportPlacing.freeNear(aim, LinesSeen.networkIn(level), level)
            val hit = minecraft.hitResult?.takeIf { it.type == HitResult.Type.BLOCK }
            free to SupportPlacing.aimedAmong(free, aim, hit?.location?.distanceTo(player.eyePosition))
        }
        return shown
    }

    fun submit(poseStack: PoseStack, collector: SubmitNodeCollector, camera: Vec3) {
        val level = Minecraft.getInstance().level ?: return
        val (free, aimed) = workedOut(level)
        if (free.isEmpty()) return
        for (look in listOf(TrackLook.GHOST, TrackLook.LAID)) {
            val drawn = free.filter { (it === aimed) == (look == TrackLook.LAID) }
            if (drawn.isEmpty()) continue
            collector.submitCustomGeometry(poseStack, TrackDrawing.renderTypeFor(look)) { pose, buffer ->
                for (place in drawn) Boxes.box(pose, buffer, LightCoordsUtil.FULL_BRIGHT, place.marker.move(camera.reverse()), look.colour)
            }
        }
    }
}
