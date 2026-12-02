package co.voik.agesandtheart.optics

import io.kotest.core.spec.style.FunSpec
import kotlin.math.abs

/** How a dispersion lens's petals slide out and in as its aperture turns (`optics/PetalMotion`). */
class PetalMotionCheck : FunSpec({
    val tenth = 100_000_000L

    infix fun Float.about(other: Float) = abs(this - other) < 1e-4f

    test("seen first, each set of petals is where its aperture puts it, without sliding") {
        for (aperture in 0..<Dispersion.APERTURES) {
            val slidOut = PetalMotion().slidOutNow(aperture, 0L)
            for (petals in LensPiece.PETALS) {
                val expected = if (aperture >= petals.opensAt) 1f else 0f
                check(slidOut.getValue(petals) == expected) { "at aperture $aperture, $petals were at ${slidOut[petals]}" }
            }
        }
    }

    test("each aperture slides out one more set: the sides, then the uprights, then the diagonals") {
        val opened = (0..<Dispersion.APERTURES).map { aperture -> LensPiece.PETALS.filter { it.opensAt <= aperture } }
        check(opened == listOf(emptyList(), listOf(LensPiece.SIDE_PETALS), LensPiece.PETALS.take(2), LensPiece.PETALS)) {
            "the apertures open $opened"
        }
    }

    test("petals slide steadily, all the way in half a second, and back the same") {
        val motion = PetalMotion()
        motion.slidOutNow(0, 0L)
        val out = (1..6).map { step -> motion.slidOutNow(1, step * tenth).getValue(LensPiece.SIDE_PETALS) }
        check(out.zip(listOf(0.2f, 0.4f, 0.6f, 0.8f, 1f, 1f)).all { (seen, expected) -> seen about expected }) { "sliding out: $out" }
        val back = (7..12).map { step -> motion.slidOutNow(0, step * tenth).getValue(LensPiece.SIDE_PETALS) }
        check(back.zip(listOf(0.8f, 0.6f, 0.4f, 0.2f, 0f, 0f)).all { (seen, expected) -> seen about expected }) { "sliding in: $back" }
    }

    test("turned back halfway, petals slide back from where they had reached") {
        val motion = PetalMotion()
        motion.slidOutNow(0, 0L)
        motion.slidOutNow(1, tenth)
        val turnedBack = motion.slidOutNow(0, 2 * tenth).getValue(LensPiece.SIDE_PETALS)
        check(turnedBack about 0f) { "after a tenth out and a tenth back, the petals were at $turnedBack" }
    }
})
