package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.client.sendToServer
import co.voik.agesandtheart.locomotion.body.BogeyBlock
import co.voik.agesandtheart.locomotion.body.BogeyPlacing
import co.voik.agesandtheart.locomotion.body.BogeyTurns
import co.voik.agesandtheart.locomotion.body.TurnBogeyPayload
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.player.LocalPlayer
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.core.Direction
import net.minecraft.world.level.Level
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import java.util.Optional

/**
 * Where the bogey the player holds would go if put now, worked out once a tick, and its ghost there, red where something is in
 * its way; and the key that turns it, going through the sides of the track its car may be on.
 */
object BogeyAimSeen {
    private var workedOutAt = Long.MIN_VALUE
    private var placing: BogeyPlacing.Placing? = null

    private var wasHeld = false

    /** Whatever was chosen for the bogeys last held is let go as one is held afresh. */
    fun tick(player: LocalPlayer) {
        val isHeld = BogeyTurns.holdsABogey(player)
        if (isHeld && !wasHeld) choose(player, null)
        wasHeld = isHeld
    }

    fun forget() {
        wasHeld = false
        workedOutAt = Long.MIN_VALUE
        placing = null
    }

    /** Turns the bogey aimed at track to the next side its car may be on. */
    fun turn(player: LocalPlayer, level: Level) {
        val aimed = placingIn(level)?.takeIf { it.mayBeTurned }?.states?.values?.firstOrNull() ?: return
        val sides = BogeyPlacing.sidesOf(aimed.getValue(BogeyBlock.ALONG))
        val next = sides[(sides.indexOf(aimed.getValue(BogeyBlock.RAIL).opposite) + 1) % sides.size]
        choose(player, next)
        workedOutAt = Long.MIN_VALUE
    }

    private fun choose(player: LocalPlayer, side: Direction?) {
        BogeyTurns.choose(player, side)
        sendToServer(TurnBogeyPayload(Optional.ofNullable(side)))
    }

    /** Its ghost, but where a dock shows one of its own there. */
    fun submitGhost(poseStack: PoseStack, collector: SubmitNodeCollector, camera: Vec3) {
        val level = Minecraft.getInstance().level ?: return
        val shown = placingIn(level)?.takeUnless { it.isAtAGhost || it.states.isEmpty() } ?: return
        val ghosts = shown.states.map { (cell, bogey) ->
            GhostBlock(Vec3.atLowerCornerOf(cell).subtract(camera), bogey, isWrong = !BogeyPlacing.hasRoomAt(cell, level))
        }
        GhostBlocks.submit(ghosts, poseStack, collector)
    }

    fun placingIn(level: Level): BogeyPlacing.Placing? {
        if (level.gameTime == workedOutAt) return placing
        workedOutAt = level.gameTime
        placing = workedOut(level)
        return placing
    }

    private fun workedOut(level: Level): BogeyPlacing.Placing? {
        val minecraft = Minecraft.getInstance()
        val player = minecraft.player ?: return null
        if (!BogeyTurns.holdsABogey(player)) return null
        val hit = (minecraft.hitResult as? BlockHitResult)?.takeIf { it.type == HitResult.Type.BLOCK }
        if (hit != null && BogeyPlacing.isPutAgainst(player, level, hit.blockPos)) {
            return BogeyPlacing.against(player, LinesSeen.networkIn(level), hit.blockPos, hit.direction)
        }
        val reachedABlockAt = hit?.location?.distanceTo(player.eyePosition)
        return BogeyPlacing.aimed(player, LinesSeen.networkIn(level), reachedABlockAt)
    }
}
