package co.voik.agesandtheart.portal

import co.voik.agesandtheart.book.LinkTarget
import co.voik.agesandtheart.book.Linking
import co.voik.agesandtheart.content.AgeComponents
import co.voik.agesandtheart.content.AgeContent
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.SectionPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.phys.Vec3
import kotlin.math.abs

/**
 * Two linking portals that are each other's ends, for what has to come *out of a portal* rather than arrive at a spot:
 * a track laid through one and the trains on it.
 *
 * A book leads to a place and not to a portal, and only one way. So the other end of a portal is the one standing
 * nearest to where its book leads, whose own book leads back to near this one.
 */
object PairedPortals {

    /** A lit portal, the level it stands in, and where its book leads. */
    class End(val level: ServerLevel, val portal: LinkingPortalShape, val leadsTo: LinkTarget)

    /** A spot in a portal's opening, and the way through it that comes out of the portal. */
    class WayOut(val end: End, val opening: BlockPos, val heading: Direction)

    sealed interface Found {
        class Out(val way: WayOut) : Found
        /** No lit portal stands near where the book leads, or it leads nowhere. */
        data object NothingThere : Found
        /** One stands there, but nothing in it leads back to near this one. */
        data object LeadsElsewhere : Found
    }

    /**
     * Where something heading [heading] into the lit portal whose opening holds [entry] comes out of its other end, as
     * far from the middle and from the sill as it went in, or as near to that as the other opening allows.
     *
     * **Whoever walks through a portal steps out before the other one**, where the book put them, so that side of each is
     * its front: into the front of one is out of the front of the other, and into the back is out of the back. It is so
     * whichever end is asked.
     */
    fun wayOut(level: ServerLevel, entry: BlockPos, heading: Direction): Found {
        val axis = level.getBlockState(entry).getOptionalValue(LinkingPortalBlock.AXIS).orElse(null)
        val here = axis?.let { LinkingPortals.portalAt(level, entry, it) }?.let { endAt(level, it) } ?: return Found.NothingThere
        val farLevel = Linking.destinationOf(here.leadsTo, level.server)?.takeIf { it != level } ?: return Found.NothingThere
        val standing = litNear(farLevel, here.leadsTo.position)
        if (standing.isEmpty()) return Found.NothingThere
        val there = standing
            .mapNotNull { endAt(farLevel, it) }
            .firstOrNull { leadsBack(it, here) }
            ?: return Found.LeadsElsewhere
        val goesInAtTheFront = heading.opposite == frontOf(here, reachedFrom = there)
        val frontThere = frontOf(there, reachedFrom = here)
        val headingOut = if (goesInAtTheFront) frontThere else frontThere.opposite
        val across = here.portal.acrossTo(entry, heading) + (there.portal.width - here.portal.width) / 2
        val up = entry.y - here.portal.bottomLeft.y
        return Found.Out(WayOut(there, there.portal.openingAt(across, up, headingOut), headingOut))
    }

    private fun endAt(level: ServerLevel, portal: LinkingPortalShape): End? =
        LinkingPortals.bookHolding(level, portal)?.get(AgeComponents.LINK_TARGET)?.let { End(level, portal, it) }

    private fun leadsBack(end: End, to: End): Boolean =
        end.leadsTo.dimension == to.level.dimension() && howFar(to.portal, end.leadsTo.position) <= REACH

    /** The side of [end] on which whoever comes through [reachedFrom] is put down, or the way they face where that is in the opening itself. */
    private fun frontOf(end: End, reachedFrom: End): Direction {
        val sill = Vec3.atCenterOf(end.portal.bottomLeft)
        val arrival = reachedFrom.leadsTo
        val across = if (end.portal.axis == Direction.Axis.X) Direction.Axis.Z else Direction.Axis.X
        val outward = Direction.fromAxisAndDirection(across, Direction.AxisDirection.POSITIVE)
        val before = arrival.position.get(across) - sill.get(across)
        val isBeforeIt = if (abs(before) > IN_THE_OPENING) before > 0 else Vec3.directionFromRotation(0f, arrival.yaw).get(across) >= 0
        return if (isBeforeIt) outward else outward.opposite
    }

    /** Every lit portal of [level] within [REACH] of [place], nearest first. Loads the chunks round it. */
    private fun litNear(level: ServerLevel, place: Vec3): List<LinkingPortalShape> {
        val middle = BlockPos.containing(place)
        val from = middle.offset(-REACH, -REACH, -REACH).atY(maxOf(middle.y - REACH, level.minY))
        val to = middle.offset(REACH, REACH, REACH).atY(minOf(middle.y + REACH, level.maxY))
        val found = mutableListOf<LinkingPortalShape>()
        val counted = HashSet<BlockPos>()
        val (first, last) = SectionPos.of(from) to SectionPos.of(to)
        for (section in SectionPos.betweenClosedStream(first.x(), first.y(), first.z(), last.x(), last.y(), last.z())) {
            val chunk = level.getChunk(section.x(), section.z())
            val holdsAny = chunk.getSection(chunk.getSectionIndexFromSectionY(section.y())).maybeHas { it.`is`(AgeContent.LINKING_PORTAL) }
            if (!holdsAny) continue
            for (at in section.blocksInside().map(BlockPos::immutable)) {
                val state = chunk.getBlockState(at)
                if (!state.`is`(AgeContent.LINKING_PORTAL) || at in counted) continue
                val portal = LinkingPortals.portalAt(level, at, state.getValue(LinkingPortalBlock.AXIS)) ?: continue
                counted += portal.opening
                found += portal
            }
        }
        return found.filter { howFar(it, place) <= REACH }.sortedBy { howFar(it, place) }
    }

    private fun howFar(portal: LinkingPortalShape, place: Vec3): Double =
        portal.opening.minOf { Vec3.atCenterOf(it).distanceTo(place) }

    /** How far from where a book leads a portal may stand and be what it leads to. */
    private const val REACH = 16

    /** How near to the middle of the opening's plane an arrival is in it rather than before or behind it. */
    private const val IN_THE_OPENING = 0.5
}
