package co.voik.agesandtheart.locomotion

import io.kotest.core.spec.style.FunSpec

/** Which of two cars gives way, as `notes/rail-cars.md` rules priority: categories first, then numbers, then who was sent first. */
class PriorityCheck : FunSpec({

    fun car(yieldsTo: YieldsTo, number: Int = Priority.USUAL_NUMBER, isOccupied: Boolean = false, isLoaded: Boolean = false) =
        Ranked(Priority(yieldsTo, number), isOccupied, isLoaded)

    test("a category taking the other in decides before numbers") {
        val yieldsToAll = car(YieldsTo.EVERY_CAR, number = 900)
        val lower = car(YieldsTo.HIGHER_PRIORITY, number = 100)
        check(PriorityRule.yieldsTo(yieldsToAll, lower))
        check(!PriorityRule.yieldsTo(lower, yieldsToAll))
    }

    test("riders and cargo are what the occupied and loaded categories give way to") {
        val yieldsToRiders = car(YieldsTo.OCCUPIED_CARS, number = 900)
        val yieldsToCargo = car(YieldsTo.LOADED_CARS, number = 900)
        val carrying = car(YieldsTo.HIGHER_PRIORITY, number = 100, isOccupied = true)
        val loaded = car(YieldsTo.HIGHER_PRIORITY, number = 100, isLoaded = true)
        check(PriorityRule.yieldsTo(yieldsToRiders, carrying))
        check(!PriorityRule.yieldsTo(yieldsToRiders, loaded))
        check(PriorityRule.yieldsTo(yieldsToCargo, loaded))
        check(!PriorityRule.yieldsTo(yieldsToCargo, carrying))
    }

    test("where both categories or neither take the other in, the higher number goes first, and equals give way to neither") {
        val high = car(YieldsTo.EVERY_CAR, number = 700)
        val low = car(YieldsTo.EVERY_CAR, number = 300)
        check(PriorityRule.yieldsTo(low, high))
        check(!PriorityRule.yieldsTo(high, low))
        val usual = car(YieldsTo.HIGHER_PRIORITY)
        check(!PriorityRule.yieldsTo(usual, usual.copy()))
    }

    test("a car yielding to none is given way to by every other, and two of them by neither") {
        val none = car(YieldsTo.NONE, number = 1)
        val highest = car(YieldsTo.HIGHER_PRIORITY, number = Priority.HIGHEST)
        check(PriorityRule.yieldsTo(highest, none))
        check(!PriorityRule.yieldsTo(none, highest))
        check(!PriorityRule.yieldsTo(none, car(YieldsTo.NONE, number = 1000)))
    }

    test("a car steps aside unless it outranks the other, and never where it yields to none") {
        val usual = car(YieldsTo.HIGHER_PRIORITY)
        val higher = car(YieldsTo.HIGHER_PRIORITY, number = 800)
        val none = car(YieldsTo.NONE)
        check(PriorityRule.stepsAsideFor(usual, usual.copy()))
        check(PriorityRule.stepsAsideFor(usual, higher))
        check(!PriorityRule.stepsAsideFor(higher, usual))
        check(!PriorityRule.stepsAsideFor(none, none.copy()))
        check(!PriorityRule.stepsAsideFor(none, usual))
    }

    test("waiting cars take free track highest first, equals in the order they came, and a loop of give-ways ends") {
        val cars = listOf(
            "first usual" to car(YieldsTo.HIGHER_PRIORITY),
            "low" to car(YieldsTo.HIGHER_PRIORITY, number = 100),
            "second usual" to car(YieldsTo.HIGHER_PRIORITY),
            "high" to car(YieldsTo.HIGHER_PRIORITY, number = 900),
        )
        val order = PriorityRule.inTurn(cars) { it.second }.map { it.first }
        check(order == listOf("high", "first usual", "second usual", "low"))
        val roundInALoop = listOf(
            "a" to car(YieldsTo.OCCUPIED_CARS, isLoaded = true),
            "b" to car(YieldsTo.HIGHER_PRIORITY, isOccupied = true),
            "c" to car(YieldsTo.LOADED_CARS, number = 600),
        )
        val (a, b, c) = roundInALoop.map { it.second }
        check(PriorityRule.yieldsTo(a, b) && PriorityRule.yieldsTo(b, c) && PriorityRule.yieldsTo(c, a))
        check(PriorityRule.inTurn(roundInALoop) { it.second }.map { it.first } == listOf("a", "c", "b"))
    }
})
