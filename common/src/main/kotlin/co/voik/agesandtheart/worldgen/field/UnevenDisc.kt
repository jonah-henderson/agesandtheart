package co.voik.agesandtheart.worldgen.field

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/** A patch of ground about [radius] across from its middle to its edge, the edge wandering in and out as [seed] draws it. */
class UnevenDisc(val radius: Double, seed: Long) {
    private val random = Random(seed)
    private val turns = List(LOBES.size) { random.nextDouble(2 * PI) }

    /** How far inside the edge a point [dx], [dz] from the middle lies, in blocks: negative outside it. */
    fun blocksInside(dx: Double, dz: Double): Double {
        val around = atan2(dz, dx)
        val edge = radius * (1.0 + LOBES.indices.sumOf { UNEVENNESS * sin(LOBES[it] * around + turns[it]) })
        return edge - hypot(dx, dz)
    }

    /** How far out a point [dx], [dz] from the middle lies: none at the middle, one at the edge. */
    fun shareOut(dx: Double, dz: Double): Double {
        val out = hypot(dx, dz)
        return out / (out + blocksInside(dx, dz)).coerceAtLeast(1.0)
    }

    private companion object {
        const val UNEVENNESS = 0.12
        val LOBES = listOf(2.0, 3.0, 5.0)
    }
}
