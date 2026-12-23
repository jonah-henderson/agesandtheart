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
            .comment("Whether the camera view turns and leans with rail cars. Disable if motion-sensitive")
            .translation("config.${Locomotion.MOD_ID}.turns_view")
            .define("turnsView", true)
        showsTrackViewWhileHolding = builder
            .comment("Whether holding track blocks should automatically show the track overlay")
            .translation("config.${Locomotion.MOD_ID}.shows_track_view_while_holding")
            .define("showsTrackViewWhileHolding", true)
        SPEC = builder.build()
    }
}
