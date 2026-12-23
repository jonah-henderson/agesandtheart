package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.panel.LampLitWhen
import co.voik.agesandtheart.locomotion.panel.LampSetting
import co.voik.agesandtheart.locomotion.panel.PanelControl
import com.google.gson.JsonPrimitive
import com.mojang.serialization.JsonOps
import io.kotest.core.spec.style.FunSpec

/** How a lamp's setting moves on as it is clicked, and that lamps saved by 0.33.0 still load, as `notes/rail-cars.md` rules them. */
class LampSettingCheck : FunSpec({

    test("a click goes through never lit, then each way of being lit steady and blinking, and round again") {
        val clicked = generateSequence(LampSetting(LampLitWhen.NEVER)) { it.next }.take(14).toList()
        check(clicked.distinct().size == 13) { "thirteen settings, never lit having no blinking one" }
        check(clicked[1] == LampSetting(LampLitWhen.ALWAYS) && clicked[2] == LampSetting(LampLitWhen.ALWAYS, isBlinking = true))
        check(clicked.last() == clicked.first()) { "and round again" }
    }

    test("each lamp 0.33.0 saved loads, its amber one as the yellow") {
        val loaded = listOf("red_lamp", "amber_lamp", "green_lamp", "blue_lamp", "white_lamp")
            .map { PanelControl.CODEC.parse(JsonOps.INSTANCE, JsonPrimitive(it)).orThrow }
        check(loaded == listOf(PanelControl.RED_LAMP, PanelControl.YELLOW_LAMP, PanelControl.GREEN_LAMP, PanelControl.BLUE_LAMP, PanelControl.WHITE_LAMP))
    }
})
