package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.client.sendToServer
import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.SetOrientationBoundaryPayload
import co.voik.agesandtheart.locomotion.track.End
import co.voik.agesandtheart.locomotion.track.Side
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import java.util.Optional
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.roundToInt

/**
 * The button on an anchor's screen that sets the side of it cars lock their orientation on: neither, then each side in
 * turn, each named by the way its track leaves the anchor.
 */
object OrientationBoundaryButton {
    private const val STEEP = 0.7
    private const val EIGHTHS = 8
    private val COMPASS = listOf("south", "south_west", "west", "north_west", "north", "north_east", "east", "south_east")

    fun of(level: Level, anchor: BlockPos, width: Int): Button {
        var locksOn = LinesSeen.networkIn(level).orientationBoundaryAt(anchor)
        return Button.builder(labelOf(level, anchor, locksOn)) { pressed ->
            locksOn = when (locksOn) {
                null -> Side.FRONT
                Side.FRONT -> Side.BACK
                Side.BACK -> null
            }
            sendToServer(SetOrientationBoundaryPayload(anchor, Optional.ofNullable(locksOn)))
            pressed.message = labelOf(level, anchor, locksOn)
            pressed.setTooltip(Tooltip.create(explanationOf(level, anchor, locksOn)))
        }.width(width).tooltip(Tooltip.create(explanationOf(level, anchor, locksOn))).build()
    }

    private fun labelOf(level: Level, anchor: BlockPos, locksOn: Side?): Component =
        if (locksOn == null) text("none") else text("locks", directionOf(level, anchor, locksOn))

    private fun explanationOf(level: Level, anchor: BlockPos, locksOn: Side?): Component =
        if (locksOn == null) text("none_explained") else text("locks_explained", directionOf(level, anchor, locksOn))

    /** The way the track leaves the anchor at [anchor] on [side], as a compass point, or up or down where it leaves steeply. */
    private fun directionOf(level: Level, anchor: BlockPos, side: Side): Component {
        val outward: Vec3 = LinesSeen.networkIn(level).outwardAt(End(anchor, side))
        val key = when {
            outward.y > STEEP -> "up"
            outward.y < -STEEP -> "down"
            else -> COMPASS[Math.floorMod((atan2(-outward.x, outward.z) / (2 * PI) * EIGHTHS).roundToInt(), EIGHTHS)]
        }
        return text("direction.$key")
    }

    private fun text(what: String, vararg about: Any): Component =
        Component.translatable("orientation_boundary.${Locomotion.MOD_ID}.$what", *about)
}
