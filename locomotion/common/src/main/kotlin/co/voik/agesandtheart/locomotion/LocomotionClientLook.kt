package co.voik.agesandtheart.locomotion

import net.neoforged.neoforge.common.ModConfigSpec

/** The companion's client settings. */
object LocomotionClientLook {

    /** Whether a rider's view turns and leans with the car. */
    val turnsView: ModConfigSpec.BooleanValue

    val SPEC: ModConfigSpec

    init {
        val builder = ModConfigSpec.Builder()
        turnsView = builder
            .comment("[AI] Whether your view turns and leans as the rail car you are in does. Turn it off if riding makes you feel ill.")
            .translation("config.${Locomotion.MOD_ID}.turns_view")
            .define("turnsView", true)
        SPEC = builder.build()
    }
}
