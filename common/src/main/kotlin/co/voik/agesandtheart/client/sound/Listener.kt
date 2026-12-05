package co.voik.agesandtheart.client.sound

import co.voik.agesandtheart.age.phenomena.Sampling
import co.voik.agesandtheart.client.Easing
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.player.LocalPlayer

/** The local player as the sky's sounds are heard: how open the sky is over them, and so how much reaches them. */
object Listener {

    /** How open the sky is over the player, eased so a doorway is a fade rather than a cut. */
    fun openness(level: ClientLevel, player: LocalPlayer): Float =
        eased.towards(Sampling.exposureAt(level, player.blockPosition()))

    /** The share of a sound carried as [carrying] that reaches [player]. */
    fun shareOf(carrying: Carrying, level: ClientLevel, player: LocalPlayer): Float =
        if (player.isUnderWater) carrying.underWater else carrying.shareAt(openness(level, player))

    fun forget() {
        eased = Easing()
    }

    private var eased = Easing()
}
