package co.voik.agesandtheart.locomotion

import net.minecraft.world.entity.player.Player

/**
 * The detailed view of the track, on a client: its anchors, docks' names, one-way arrows and transfers, shown while its key
 * has toggled it on, or while the track wrench is in hand, or track, an anchor or a turntable where the client's setting allows.
 */
object TrackView {
    /** Toggled by this client's key; it stays false on a server, which shows nobody the view. */
    var isToggledOn: Boolean = false

    fun isShownTo(player: Player): Boolean {
        if (!player.level().isClientSide) return false
        val holdsTheWrench = TrackWrench.heldBy(player) != null
        val holdsTrackOrAnchors = TrackAnchorBlock.isLookingForAnchors(player)
        return isToggledOn || holdsTheWrench || (holdsTrackOrAnchors && LocomotionClientLook.showsTrackViewWhileHolding.get())
    }
}
