package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.Locomotion
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.KeyMapping

/** The keys that turn an anchor and switch the side track leaves it by, while holding track: each loader registers [ALL] and [CATEGORY] its own way. */
object TrackKeys {
    val CATEGORY = KeyMapping.Category(Locomotion.id("track"))

    /** Goes through the axes that turn the anchor: yaw, pitch and roll. */
    val NEXT_AXIS = mapping("next_axis", InputConstants.KEY_R)

    /** Goes through the axes that move its track: east, up and south. */
    val NEXT_NUDGE = mapping("next_nudge", InputConstants.KEY_G)
    val TURN_BACK = mapping("turn_back", InputConstants.KEY_COMMA)
    val TURN_ON = mapping("turn_on", InputConstants.KEY_PERIOD)
    val RESET_AXIS = mapping("reset_axis", InputConstants.KEY_BACKSPACE)
    val RESET_ALL = mapping("reset_all", InputConstants.KEY_DELETE)
    val SWITCH_SIDE = mapping("switch_side", InputConstants.KEY_X)
    val STEP_SIZE = mapping("step_size", InputConstants.KEY_M)
    val LAYING_MODE = mapping("laying_mode", InputConstants.KEY_N)

    /** Held, the wheel turns the anchor, and the next-axis and next-nudge keys go back one. */
    val TURN_WITH_THE_WHEEL = mapping("turn_with_the_wheel", InputConstants.KEY_LALT)

    /** Held, both ends of a span laid are squared to the world, and an anchor laid from is squared as it is clicked. */
    val SQUARE_TO_THE_WORLD = mapping("square_to_the_world", InputConstants.KEY_LCONTROL)

    /** Holds the preview of the track being laid where it is, wherever the player then looks, and lets it go again. */
    val HOLD_PREVIEW = mapping("hold_preview", InputConstants.KEY_H)

    /** Toggles the track view, with or without anything in hand. */
    val TRACK_VIEW = mapping("track_view", InputConstants.KEY_J)

    val ALL: List<KeyMapping> = listOf(NEXT_AXIS, NEXT_NUDGE, TURN_BACK, TURN_ON, RESET_AXIS, RESET_ALL, SWITCH_SIDE, STEP_SIZE, LAYING_MODE, TURN_WITH_THE_WHEEL, SQUARE_TO_THE_WORLD, HOLD_PREVIEW, TRACK_VIEW)

    private fun mapping(name: String, key: Int) = KeyMapping("key.${Locomotion.MOD_ID}.$name", key, CATEGORY)
}
