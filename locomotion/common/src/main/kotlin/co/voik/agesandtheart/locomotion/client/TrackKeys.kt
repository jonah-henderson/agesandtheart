package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.Locomotion
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.KeyMapping

/** The keys that turn an anchor and switch the side track leaves it by, while holding track: each loader registers [ALL] and [CATEGORY] its own way. */
object TrackKeys {
    val CATEGORY = KeyMapping.Category(Locomotion.id("track"))

    val NEXT_AXIS = mapping("next_axis", InputConstants.KEY_R)
    val TURN_BACK = mapping("turn_back", InputConstants.KEY_COMMA)
    val TURN_ON = mapping("turn_on", InputConstants.KEY_PERIOD)
    val RESET_AXIS = mapping("reset_axis", InputConstants.KEY_BACKSPACE)
    val RESET_ALL = mapping("reset_all", InputConstants.KEY_DELETE)
    val SWITCH_SIDE = mapping("switch_side", InputConstants.KEY_X)

    val ALL: List<KeyMapping> = listOf(NEXT_AXIS, TURN_BACK, TURN_ON, RESET_AXIS, RESET_ALL, SWITCH_SIDE)

    private fun mapping(name: String, key: Int) = KeyMapping("key.${Locomotion.MOD_ID}.$name", key, CATEGORY)
}
