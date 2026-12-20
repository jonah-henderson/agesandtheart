package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.body.Aim
import co.voik.agesandtheart.locomotion.body.BogeyBlock
import co.voik.agesandtheart.locomotion.body.BogeyItem
import co.voik.agesandtheart.locomotion.body.BogeyPlacing
import net.minecraft.client.Minecraft
import net.minecraft.world.InteractionHand
import net.minecraft.world.level.Level
import net.minecraft.world.phys.HitResult

/** Where the bogey the player holds would go if put now, worked out once a tick for whatever draws it. */
object BogeyAimSeen {
    private var workedOutAt = Long.MIN_VALUE
    private var placing: BogeyPlacing.Placing? = null

    fun placingIn(level: Level): BogeyPlacing.Placing? {
        if (level.gameTime == workedOutAt) return placing
        workedOutAt = level.gameTime
        placing = workedOut(level)
        return placing
    }

    private fun workedOut(level: Level): BogeyPlacing.Placing? {
        val minecraft = Minecraft.getInstance()
        val player = minecraft.player ?: return null
        val bogey = InteractionHand.entries.firstNotNullOfOrNull { (player.getItemInHand(it).item as? BogeyItem)?.block as? BogeyBlock } ?: return null
        val hit = minecraft.hitResult?.takeIf { it.type == HitResult.Type.BLOCK }
        val reachedABlockAt = hit?.location?.distanceTo(player.eyePosition)
        return BogeyPlacing.aimed(Aim.of(player), bogey, LinesSeen.networkIn(level), level, reachedABlockAt)
    }
}
