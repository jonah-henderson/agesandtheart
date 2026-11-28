package co.voik.agesandtheart.client.mirror

import net.minecraft.world.phys.Vec3

/**
 * Which plane of mirrors shows the reflection, chosen afresh each frame from every mirror facing the eye.
 *
 * Each mirror is scored by how far its glass is from the eye, made longer the further it lies from the middle of the
 * view ([scoreOf]); a plane scores as its best mirror, and the lowest score wins. The plane already shown is held until
 * another scores clearly better ([CLEARLY_BETTER]), so two planes about level do not trade the reflection back and forth.
 */
class MirrorChoice {
    private var held: MirrorPlane? = null
    private var heldScore = Double.MAX_VALUE
    private var best: MirrorPlane? = null
    private var bestScore = Double.MAX_VALUE

    /** A mirror whose glass is [glass] was seen this frame, scoring [score]. */
    fun offer(glass: MirrorPlane, score: Double) {
        if (glass.key == held?.key) heldScore = minOf(heldScore, score)
        if (score < bestScore) {
            best = glass
            bestScore = score
        }
    }

    /** The plane to show this frame, or null where no mirror was seen; and ready for the next frame's offers. */
    fun choose(): MirrorPlane? {
        val heldWasSeen = heldScore < Double.MAX_VALUE
        val challengerIsClearlyBetter = bestScore < heldScore * CLEARLY_BETTER
        val chosen = if (heldWasSeen && !challengerIsClearlyBetter) held else best
        held = chosen
        heldScore = Double.MAX_VALUE
        best = null
        bestScore = Double.MAX_VALUE
        return chosen
    }

    companion object {
        /** How much better than the plane shown another must score to take its place. */
        const val CLEARLY_BETTER = 0.75

        /** How much longer a mirror at the edge of sight counts than one straight ahead, beyond its distance. */
        private const val OFF_CENTRE_COSTS = 4.0

        private const val HALF = 0.5
        private const val STRAIGHT_AHEAD = 1.0

        /**
         * A mirror's score from [eye] looking along [look] (a unit vector): the distance to the nearest point of its
         * glass, made up to five times longer as the glass's middle moves from straight ahead to beside the eye.
         */
        fun scoreOf(eye: Vec3, look: Vec3, glass: MirrorPlane): Double {
            val towardTheMiddle = glass.point.subtract(eye)
            val offCentre = STRAIGHT_AHEAD - look.dot(towardTheMiddle.normalize()).coerceIn(0.0, STRAIGHT_AHEAD)
            return nearestOnTheGlass(eye, glass).distanceTo(eye) * (STRAIGHT_AHEAD + OFF_CENTRE_COSTS * offCentre)
        }

        /** The point of a one-block pane, centred on [glass]'s point, nearest [eye]. */
        private fun nearestOnTheGlass(eye: Vec3, glass: MirrorPlane): Vec3 {
            val (across, up) = acrossAndUp(glass.facing)
            val fromTheMiddle = eye.subtract(glass.point)
            val alongAcross = fromTheMiddle.dot(across).coerceIn(-HALF, HALF)
            val alongUp = fromTheMiddle.dot(up).coerceIn(-HALF, HALF)
            return glass.point.add(across.scale(alongAcross)).add(up.scale(alongUp))
        }
    }
}
