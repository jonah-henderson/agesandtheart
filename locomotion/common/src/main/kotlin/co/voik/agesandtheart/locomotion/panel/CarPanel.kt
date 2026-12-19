package co.voik.agesandtheart.locomotion.panel

import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/**
 * The debug car's own panel, until custom cars carry panels: a panel's block set on a stand in front of its first seat,
 * turned to face it, and measured from the middle of the car's floor as the rest of the car is.
 */
object CarPanel {
    /** The corner of the panel's block, before it is turned right round to face the seat. */
    val CORNER = Vec3(-0.5, 0.5, -1.4)

    /** What the panel stands on. */
    val STAND = AABB(-0.5, 0.0, -1.3, 0.5, CORNER.y, -0.55)

    /** How far a rider's hand reaches in the car, in blocks. */
    private const val REACH = 3.0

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

    /** [inCar], measured from the car's floor, in the panel's block as it is drawn: turned right round to face the seat. */
    fun inThePanel(inCar: Vec3): Vec3 = Vec3(CORNER.x + 1 - inCar.x, inCar.y - CORNER.y, CORNER.z + 1 - inCar.z)

    /** The press a rider at [eye] looking along [look], both measured in the car, makes on [layout], if any. */
    fun pressAimedAt(layout: PanelLayout, eye: Vec3, look: Vec3): PanelPress? =
        PanelFace.pressFrom(layout, inThePanel(eye), inThePanel(eye.add(look.scale(REACH))))
}
