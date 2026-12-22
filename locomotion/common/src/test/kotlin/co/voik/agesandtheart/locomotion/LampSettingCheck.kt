package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.panel.LampLitWhen
import co.voik.agesandtheart.locomotion.panel.LampSetting
import io.kotest.core.spec.style.FunSpec

/** How a lamp's setting moves on as it is clicked, as `notes/rail-cars.md` rules it. */
class LampSettingCheck : FunSpec({

    test("a click goes through never lit, then each way of being lit steady and blinking, and round again") {
        val clicked = generateSequence(LampSetting(LampLitWhen.NEVER)) { it.next }.take(14).toList()
        check(clicked.distinct().size == 13) { "thirteen settings, never lit having no blinking one" }
        check(clicked[1] == LampSetting(LampLitWhen.ALWAYS) && clicked[2] == LampSetting(LampLitWhen.ALWAYS, isBlinking = true))
        check(clicked.last() == clicked.first()) { "and round again" }
    }
})
