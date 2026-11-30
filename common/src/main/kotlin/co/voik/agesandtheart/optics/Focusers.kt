package co.voik.agesandtheart.optics

import co.voik.agesandtheart.optics.ReflectorBlock.Mirror
import net.minecraft.core.Direction
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BooleanProperty
import org.joml.Matrix3f
import org.joml.Quaternionf
import org.joml.Vector3f

/**
 * Where a merger's two inputs, or a splitter's two outputs, stand about the face its fixed focuser is at: across from
 * each other at its sides, the T; or one opposite the fixed face and the other at its left or right, the L. Using it
 * goes round them in this order.
 */
enum class Focusing {
    ACROSS,
    LEFT,
    RIGHT,
    ;

    fun next(back: Boolean): Focusing = entries[Math.floorMod(ordinal + if (back) -1 else 1, entries.size)]
}

/**
 * The two focusers of a merger or splitter that turn, about the fixed one at the [first][Mirror.first] of its faces.
 * Its turned face, the `second`, is the side an L's turning focuser stands at; a T's are both its sides, and [ACROSS]
 * says it is one. Each block says which side is its left, as the player placing it sees it.
 */
object TurningFocusers {
    /** Whether its turning focusers stand across from each other at its sides, the T. */
    val ACROSS: BooleanProperty = BooleanProperty.create("across")

    /**
     * The left of a splitter or merger of [faces], [inverted] or not, as the player placing it sees it: looking along
     * the way light goes at its fixed focuser, away from them where it [fixedFacesAway], with its handle up.
     */
    fun leftOf(faces: Mirror, inverted: Boolean, fixedFacesAway: Boolean): Direction {
        val lookingAlong = if (fixedFacesAway) faces.first else faces.first.opposite
        return leftLookingAlong(lookingAlong, ReflectorBlock.handleAt(faces.pivot, inverted))
    }

    fun focusingOf(faces: Mirror, left: Direction, across: Boolean): Focusing = when {
        across -> Focusing.ACROSS
        faces.second == left -> Focusing.LEFT
        else -> Focusing.RIGHT
    }

    /** Its faces with [focusing]: the same fixed face, and its turned face the side an L's focuser stands at. */
    fun facesFor(faces: Mirror, left: Direction, focusing: Focusing): Mirror {
        val side = when (focusing) {
            Focusing.ACROSS, Focusing.LEFT -> left
            Focusing.RIGHT -> left.opposite
        }
        return Mirror.of(faces.first, side)
    }

    /** The faces its turning focusers stand at. */
    fun facesOf(faces: Mirror, left: Direction, focusing: Focusing): List<Direction> {
        val opposite = faces.first.opposite
        return when (focusing) {
            Focusing.ACROSS -> listOf(left, left.opposite)
            Focusing.LEFT -> listOf(opposite, left)
            Focusing.RIGHT -> listOf(opposite, left.opposite)
        }
    }

    /**
     * The faces a merger or splitter of [plane] is placed with, its fixed face pointing away from the placer, or toward
     * them where not [fixedFacesAway], as near their look as its plane allows. A vertical one placed against the side
     * of a block pivots on that block, so its base can stand against it.
     */
    fun placed(plane: OpticPlane, context: BlockPlaceContext, fixedFacesAway: Boolean): Mirror {
        val clicked = context.clickedFace
        val isAgainstASide = plane == OpticPlane.VERTICAL && clicked.axis.isHorizontal
        val pivot = if (isAgainstASide) clicked.axis else plane.placed(context).pivot
        val away = context.nearestLookingDirections.first { it.axis != pivot }
        val fixed = if (fixedFacesAway) away else away.opposite
        val side = Direction.entries.first { it.axis != pivot && it.axis != fixed.axis }
        return Mirror.of(fixed, side)
    }

    /** [state], whose faces are [faces] and its left [left], with its turning focusers where [focusing] puts them. */
    fun focused(state: BlockState, faces: Mirror, left: Direction, focusing: Focusing): BlockState {
        val isAcross = focusing == Focusing.ACROSS
        return state.setValue(HalfSilvered.FACES, facesFor(faces, left, focusing)).setValue(ACROSS, isAcross)
    }
}

/** The left of something looking along [forward] with its handle at [handle] above it. */
fun leftLookingAlong(forward: Direction, handle: Direction): Direction =
    Direction.getApproximateNearest(handle.unitVec3.cross(forward.unitVec3))

/**
 * A housed optic's orientation, its handle at [handle] and its fixed focuser at [fixed], and the turn that carries it
 * there from how it is modelled: handle up, fixed focuser south.
 */
fun housedOrientation(fixed: Direction, handle: Direction): Quaternionf {
    val across = Vector3f(handle.unitVec3f).cross(fixed.unitVec3f)
    val placed = Matrix3f(Vector3f(handle.unitVec3f), Vector3f(fixed.unitVec3f), across)
    return placed.mul(Matrix3f(MODELLED_HOUSED).transpose()).getNormalizedRotation(Quaternionf())
}

private val MODELLED_HOUSED = Matrix3f(Direction.UP.unitVec3f, Direction.SOUTH.unitVec3f, Direction.EAST.unitVec3f)

/**
 * A merger's or splitter's turning focusers easing from where they stood to where its [Focusing] now puts them, on the
 * client. Each is modelled in the T; in an L, the one on the side the L leaves turns a quarter about the handle to
 * stand opposite the fixed focuser, the left one by [leftTurn] and the right one the other way.
 */
class FocuserTurning(private val leftTurn: Float) {
    private var shown: Focusing? = null
    private var turnedFrom: Focusing? = null
    private var turnStartedNanos = 0L

    /** How far the left and right focusers are turned to show [focusing] now, part of the way through any turn. */
    fun turnsNow(focusing: Focusing, nowNanos: Long): Pair<Float, Float> {
        val wasShowing = shown
        if (wasShowing == null) {
            shown = focusing
        } else if (wasShowing != focusing) {
            turnedFrom = wasShowing
            shown = focusing
            turnStartedNanos = nowNanos
        }
        val from = turnedFrom ?: return turnsOf(focusing)
        val progress = ((nowNanos - turnStartedNanos) / MirrorTurning.TURN_NANOS).toFloat()
        if (progress >= 1f) {
            turnedFrom = null
            return turnsOf(focusing)
        }
        val eased = MirrorTurning.eased(progress)
        val (leftWas, rightWas) = turnsOf(from)
        val (leftNow, rightNow) = turnsOf(focusing)
        fun between(was: Float, now: Float) = was + (now - was) * eased
        return between(leftWas, leftNow) to between(rightWas, rightNow)
    }

    private fun turnsOf(focusing: Focusing): Pair<Float, Float> = when (focusing) {
        Focusing.ACROSS -> 0f to 0f
        Focusing.LEFT -> 0f to -leftTurn
        Focusing.RIGHT -> leftTurn to 0f
    }

    companion object {
        const val QUARTER_TURN = (Math.PI / 2).toFloat()
    }
}
