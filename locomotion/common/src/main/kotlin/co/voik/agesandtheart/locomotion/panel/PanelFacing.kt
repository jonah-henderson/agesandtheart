package co.voik.agesandtheart.locomotion.panel

import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.track.DoorSide
import com.mojang.serialization.Codec
import net.minecraft.core.Direction
import net.minecraft.util.StringRepresentable
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.sign

/** Whose forward the controls on a panel go by: its user's, looking at it, or the car's own. */
enum class ControlsFollow(private val key: String) : StringRepresentable {
    PANEL("panel"),
    CAR("car"),
    ;

    override fun getSerializedName(): String = key

    val other: ControlsFollow get() = if (this == PANEL) CAR else PANEL

    companion object {
        val CODEC: Codec<ControlsFollow> = StringRepresentable.fromEnum(ControlsFollow::values)
    }
}

/**
 * Which way the controls on a panel point: whether forward on them is the way the car faces along its track, [forward] being 1,
 * or backwards, -1; and the side of the car its user sees [ahead] of them.
 */
data class PanelFacing(val forward: Int, private val ahead: DoorSide) {

    /** The side of the car whose doors are on [side] as the panel's user sees it. */
    fun sideOf(side: DoorSide): DoorSide {
        val asSeen = ROUND_THE_CAR.indexOf(side)
        if (asSeen < 0) return side
        return ROUND_THE_CAR[(asSeen + ROUND_THE_CAR.indexOf(ahead)) % ROUND_THE_CAR.size]
    }

    companion object {
        /** As the car faces. */
        val AS_THE_CAR = PanelFacing(forward = 1, ahead = DoorSide.FRONT)

        /** The car's sides, clockwise from above. */
        private val ROUND_THE_CAR = listOf(DoorSide.FRONT, DoorSide.RIGHT, DoorSide.BACK, DoorSide.LEFT)

        /** How near along the track one looks to be looking along it, as a cosine; and how level track is to have a way to look. */
        private const val ALONG_THE_TRACK = 0.5
        private const val LEVEL_ENOUGH = 0.5

        /**
         * That of a panel whose user looks along [look], in the world, on a car standing as [pose] says which faces [onward]
         * along its track. Looking along the track, forward is the way they look, whichever side of the car that is; looking
         * across it, forward is the car's, unless they look to its back; and on track running up, it is always the car's.
         */
        fun of(look: Vec3, pose: CarPose, onward: Vec3): PanelFacing {
            val inTheCar = pose.turnedBack(look)
            val ahead = when (Direction.getApproximateNearest(inTheCar.x, 0.0, inTheCar.z)) {
                Direction.EAST -> DoorSide.RIGHT
                Direction.SOUTH -> DoorSide.BACK
                Direction.WEST -> DoorSide.LEFT
                else -> DoorSide.FRONT
            }
            val levelOnward = Vec3(onward.x, 0.0, onward.z)
            if (levelOnward.length() < LEVEL_ENOUGH) return PanelFacing(forward = 1, ahead)
            val along = levelOnward.normalize().dot(Vec3(look.x, 0.0, look.z).normalize())
            val forward = when {
                abs(along) > ALONG_THE_TRACK -> sign(along).toInt()
                ahead == DoorSide.BACK -> -1
                else -> 1
            }
            return PanelFacing(forward, ahead)
        }
    }
}
