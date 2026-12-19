package co.voik.agesandtheart.locomotion.panel

import co.voik.agesandtheart.locomotion.body.BodyPanel
import co.voik.agesandtheart.locomotion.body.CarBody
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** What the panel in [cell] of a car's body carries. */
data class LinePanel(val cell: BlockPos, val layout: PanelLayout) {
    companion object {
        val CODEC: Codec<LinePanel> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.fieldOf("cell").forGetter(LinePanel::cell),
                PanelLayout.CODEC.fieldOf("layout").forGetter(LinePanel::layout),
            ).apply(instance, ::LinePanel)
        }
    }
}

/** Where a rider aims at a car's panel: the panel's cell, and the press. */
data class AimedPress(val cell: BlockPos, val press: PanelPress)

/** The instrument panels a car's body carries, worked from inside it, measured from the middle of its floor as the rest of it is. */
object CarPanels {
    /** How far a rider's hand reaches in the car, in blocks. */
    private const val REACH = 3.0
    private const val HALF_A_BLOCK = 0.5
    private const val QUARTER_TURN = 90.0

    /** What a new car's panel carries: every control the line has a command for, and a few displays. */
    val FIRST_LAYOUT = PanelLayout(
        listOf(
            PlacedControl(PanelControl.STATION_SELECTOR, 0, 0),
            PlacedControl(PanelControl.SINGLE_STICK_THROTTLE, 3, 0),
            PlacedControl(PanelControl.LIFT_BUTTONS, 5, 0),
            PlacedControl(PanelControl.GO, 0, 2),
            PlacedControl(PanelControl.STOP, 1, 2),
            PlacedControl(PanelControl.TURN_ROUND, 2, 2),
            PlacedControl(PanelControl.NEXT_STOP, 3, 2),
            PlacedControl(PanelControl.LOCK_ORIENTATION, 0, 3),
            PlacedControl(PanelControl.SWING_LOCK, 1, 3),
            PlacedControl(PanelControl.COMPENSATION, 2, 3),
            PlacedControl(PanelControl.SPEED_GAUGE, 3, 3),
            PlacedControl(PanelControl.GREEN_LAMP, 4, 3),
            PlacedControl(PanelControl.RED_LAMP, 5, 3),
        ),
    )

    /** How far a panel facing [facing] is turned clockwise from north, seen from above, as its blockstate turns its model. */
    fun turnFromNorth(facing: Direction): Double = ((facing.get2DDataValue() + 2) % 4) * QUARTER_TURN

    /** [inCar], measured from the car's floor, in [panel]'s block as its model has it facing north. */
    fun inThePanel(body: CarBody, panel: BodyPanel, inCar: Vec3): Vec3 {
        val within = inCar.subtract(body.fromFloor(panel.cell))
        val angle = Math.toRadians(turnFromNorth(panel.facing))
        val x = within.x - HALF_A_BLOCK
        val z = within.z - HALF_A_BLOCK
        val turnedX = x * cos(angle).roundToInt() + z * sin(angle).roundToInt()
        val turnedZ = -x * sin(angle).roundToInt() + z * cos(angle).roundToInt()
        return Vec3(turnedX + HALF_A_BLOCK, within.y, turnedZ + HALF_A_BLOCK)
    }

    /** The press a rider at [eye] looking along [look], both measured in the car, makes on the nearest of [body]'s panels they reach. */
    fun pressAimedAt(body: CarBody, layoutOf: (BlockPos) -> PanelLayout, eye: Vec3, look: Vec3): AimedPress? {
        val reached = eye.add(look.scale(REACH))
        return body.panels
            .sortedBy { body.fromFloor(it.cell).add(HALF_A_BLOCK, HALF_A_BLOCK, HALF_A_BLOCK).distanceToSqr(eye) }
            .firstNotNullOfOrNull { panel ->
                PanelFace.pressFrom(layoutOf(panel.cell), inThePanel(body, panel, eye), inThePanel(body, panel, reached))?.let { AimedPress(panel.cell, it) }
            }
    }
}
