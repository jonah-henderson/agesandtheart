package co.voik.agesandtheart.locomotion

import io.kotest.core.spec.style.FunSpec

/** A lever takes each notch it passes on its way, and none it only started beside; let go, it settles into the nearest. */
class LeverMotionCheck : FunSpec({
    val lever = Lever.THROTTLE
    val ticksANotch = 1 / lever.notchesATick

    test("held forward from stop, it reaches each notch in turn and stops at the last") {
        val held = LeverMotion(0.0, lever.highest, startedAt = 0, movesTheCar = true)
        val reached = (0..(ticksANotch * 5).toInt()).map { held.notchReachedAt(lever, it.toDouble()) }
        check(reached.filterNotNull().distinct() == listOf(0, 1, 2, 3, 4))
        check(held.isDoneAt(lever, ticksANotch * 4))
        check(!held.isDoneAt(lever, ticksANotch * 3.5))
    }

    test("let go short of a notch it has not reached, it goes back without taking the one ahead") {
        val settling = LeverMotion(1.4, LeverMotion.nearestNotch(lever, 1.4), startedAt = 0, movesTheCar = true)
        check(settling.toward == 1)
        check(settling.notchReachedAt(lever, 0.0) == null)
        check(settling.notchReachedAt(lever, ticksANotch) == 1)
    }

    test("let go past halfway, it goes on into the next notch") {
        val settling = LeverMotion(1.6, LeverMotion.nearestNotch(lever, 1.6), startedAt = 0, movesTheCar = true)
        check(settling.toward == 2)
        check(settling.notchReachedAt(lever, 0.0) == null)
        check(settling.notchReachedAt(lever, ticksANotch) == 2)
    }

    test("held back from a forward notch, it passes stop into reverse") {
        val pulled = LeverMotion(2.0, lever.lowest, startedAt = 0, movesTheCar = true)
        val reached = (0..(ticksANotch * 7).toInt()).mapNotNull { pulled.notchReachedAt(lever, it.toDouble()) }.distinct()
        check(reached == listOf(2, 1, 0, -1, -2, -3, -4))
    }

    test("it never goes past its end, nor moves before it set off") {
        val held = LeverMotion(3.0, lever.highest, startedAt = 100, movesTheCar = true)
        check(held.positionAt(lever, 50.0) == 3.0)
        check(held.positionAt(lever, 10_000.0) == 4.0)
        check(LeverMotion.nearestNotch(Lever.STEERING, 2.7) == Lever.STEERING.highest)
    }
})
