package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.panel.ControlsFollow
import co.voik.agesandtheart.locomotion.panel.PanelControl
import co.voik.agesandtheart.locomotion.panel.PanelFacing
import co.voik.agesandtheart.locomotion.panel.PanelLayout
import co.voik.agesandtheart.locomotion.panel.PlacedControl
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.track.DoorSide
import com.mojang.serialization.JsonOps
import io.kotest.core.spec.style.FunSpec
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3
import org.joml.Quaterniond

/** Which way a panel's controls point, by the way its user looks at it. */
class PanelFacingCheck : FunSpec({
    val up = Vec3(0.0, 1.0, 0.0)

    /** The facing of a panel whose user looks [look] in a car whose front is turned to [front], and which goes along its track to [onward]. */
    fun facing(look: Direction, front: Direction, onward: Vec3): PanelFacing {
        val pose = CarPose.turnedAs(CarPose(Vec3.ZERO, front.unitVec3, Quaterniond(), Vec3.ZERO), CarPose.uprightFacing(front.toYRot().toDouble()))
        return PanelFacing.of(look.unitVec3, pose, onward)
    }

    test("forward is the way the user looks, whichever way the car stands on its track") {
        for (front in Direction.Plane.HORIZONTAL) {
            val onward = front.unitVec3
            check(facing(front, front, onward).forward == 1) { "ahead, in a car facing $front" }
            check(facing(front.opposite, front, onward).forward == -1) { "to the back, in a car facing $front" }
            for (side in listOf(front.clockWise, front.counterClockWise)) {
                check(facing(side, front, onward).forward == 1) { "a side has only the car to go by, in one facing $front" }
                check(facing(side, front, side.unitVec3).forward == 1) { "looking the way a car facing $front slides sideways" }
                check(facing(side, front, side.opposite.unitVec3).forward == -1) { "looking against the way a car facing $front slides sideways" }
            }
            check(facing(front.opposite, front, up).forward == 1) { "on track running up" }
        }
    }

    test("doors are on the side the user sees them, and those above and below stay there") {
        val north = Direction.NORTH.unitVec3
        val toTheBack = facing(Direction.SOUTH, Direction.NORTH, north)
        check(toTheBack.sideOf(DoorSide.LEFT) == DoorSide.RIGHT && toTheBack.sideOf(DoorSide.FRONT) == DoorSide.BACK)
        val toTheRight = facing(Direction.EAST, Direction.NORTH, north)
        check(toTheRight.sideOf(DoorSide.FRONT) == DoorSide.RIGHT && toTheRight.sideOf(DoorSide.LEFT) == DoorSide.FRONT)
        check(toTheRight.sideOf(DoorSide.TOP) == DoorSide.TOP)
    }

    test("a panel goes by its user until a control on it says the car, and is saved so") {
        val direction = PlacedControl(PanelControl.CONTROL_DIRECTION, 0, 0)
        val layout = PanelLayout().with(direction).with(PlacedControl(PanelControl.CONTROL_DIRECTION, 1, 0))
        check(PanelLayout().follows == ControlsFollow.PANEL && layout.follows == ControlsFollow.PANEL)
        val clicked = layout.withModeMovedOn(layout.placed.last())
        check(clicked.placed.all { it.follows == ControlsFollow.CAR })
        val saved = PanelLayout.CODEC.encodeStart(JsonOps.INSTANCE, clicked).orThrow
        check(PanelLayout.CODEC.parse(JsonOps.INSTANCE, saved).orThrow == clicked)
    }
})
