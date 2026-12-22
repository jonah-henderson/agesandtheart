package co.voik.agesandtheart.locomotion

import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.player.Player

/**
 * The detailed view of the track, on a client: its anchors, docks' names, one-way arrows and transfers, shown while its key
 * has toggled it on, or while track, an anchor or the one-way sign is in hand where the client's setting allows.
 */
object TrackView {
    /** Toggled by this client's key; it stays false on a server, which shows nobody the view. */
    var isToggledOn: Boolean = false

    fun isShownTo(player: Player): Boolean {
        if (!player.level().isClientSide) return false
        val holdsTheSign = InteractionHand.entries.any { player.getItemInHand(it).item is OneWaySignItem }
        val holdsWhatWorksTrack = TrackAnchorBlock.isLookingForAnchors(player) || holdsTheSign
        return isToggledOn || (holdsWhatWorksTrack && LocomotionClientLook.showsTrackViewWhileHolding.get())
    }
}
