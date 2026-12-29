package co.voik.agesandtheart.age.phenomena

import co.voik.agesandtheart.age.Manifestation
import co.voik.agesandtheart.age.Spending
import co.voik.agesandtheart.age.aspect.Recurrence
import io.kotest.core.spec.style.FunSpec
import kotlin.math.abs

/** What a collapsing Age rolled climbs to its strongest, and nothing it did not roll comes of it. */
class EscalationCheck : FunSpec({

    val ceilings = Manifestation.entries.associateWith { manifestation -> manifestation.dials.associateWith { 2 } }
    val bought = Spending(
        mapOf(
            Manifestation.COLLAPSE to mapOf("spread" to 1),
            Manifestation.GALE to mapOf(Manifestation.WINDS_PUSH to 1),
            Manifestation.DELUGE to mapOf(Manifestation.DELUGE.dials.first() to 1),
        ),
        ceilings,
    )
    val collapsing = Escalation(bought, CollapseCourse(BEGINS, ENDS))

    test("what was rolled climbs to its strongest by half way, and stays there") {
        val halfWay = (BEGINS + ENDS) / 2
        fun pushAt(time: Long) = collapsing.at(time).reach(Manifestation.GALE, Manifestation.WINDS_PUSH)
        check(pushAt(BEGINS) == 0.5) { "the climb began at ${pushAt(BEGINS)}" }
        check(pushAt((BEGINS + halfWay) / 2) == 0.75) { "half climbed, a gale pushed at ${pushAt((BEGINS + halfWay) / 2)}" }
        for (time in listOf(halfWay, ENDS, ENDS * 100)) {
            check(collapsing.at(time).reach(Manifestation.GALE) == 1.0) { "at $time a gale was at ${collapsing.at(time).reach(Manifestation.GALE)}" }
        }
    }

    test("a deluge, the collapse and what was never rolled stay as they were bought") {
        val climbed = collapsing.at(ENDS)
        for (manifestation in Manifestation.entries - Manifestation.GALE) {
            check(climbed.reach(manifestation) == bought.reach(manifestation)) { "${manifestation.key} climbed" }
        }
        check(climbed.bought(Manifestation.GALE) == bought.bought(Manifestation.GALE)) { "the climb was counted as bought" }
    }

    /** Spells are drawn at a share that rises with the climb, so one must not be blown up part-way through. */
    test("a gale climbing never jumps") {
        var was = 0.0
        for (seed in 1L..SEEDS) {
            for (time in 0L..ENDS * 2) {
                val dials = GaleDials.of(collapsing.at(time))
                val lying = Gale.blowingAt(seed, time, Recurrence.ORDINARY, dials) { GaleDials.of(collapsing.at(it)).often }?.lying ?: 0.0
                if (time > 0L) check(abs(lying - was) < MOST_A_TICK_MAY_RISE) { "a gale jumped from $was to $lying at $time" }
                was = lying
            }
        }
    }
})

private const val BEGINS = 1000L
private const val ENDS = 9000L
private const val SEEDS = 20L
private const val MOST_A_TICK_MAY_RISE = 0.01
