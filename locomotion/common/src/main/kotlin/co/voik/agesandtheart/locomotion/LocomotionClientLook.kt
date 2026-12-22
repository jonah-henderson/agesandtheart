package co.voik.agesandtheart.locomotion

import net.neoforged.neoforge.common.ModConfigSpec

/** The companion's client settings. */
object LocomotionClientLook {

    /** Whether a rider's view turns and leans with the car. */
    val turnsView: ModConfigSpec.BooleanValue

    /** Whether the track view shows while track, an anchor or the one-way sign is in hand, as well as while its key has it on. */
    val showsTrackViewWhileHolding: ModConfigSpec.BooleanValue

    val SPEC: ModConfigSpec

    init {
        val builder = ModConfigSpec.Builder()
        turnsView = builder
            .comment("[AI] Whether your view turns and leans as the rail car you are in does. Turn it off if riding makes you feel ill.")
            .translation("config.${Locomotion.MOD_ID}.turns_view")
            .define("turnsView", true)
        showsTrackViewWhileHolding = builder
            .comment("[AI] Whether the track view (docks' names and one-way arrows) shows whenever you hold track, an anchor or a one-way sign, as well as while its key has it on.")
            .translation("config.${Locomotion.MOD_ID}.shows_track_view_while_holding")
            .define("showsTrackViewWhileHolding", true)
        SPEC = builder.build()
    }
}
