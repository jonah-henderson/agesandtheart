package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.client.sendToServer
import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.LocomotionContent
import co.voik.agesandtheart.locomotion.LookTarget
import co.voik.agesandtheart.locomotion.MineSpanPayload
import co.voik.agesandtheart.locomotion.MinedSpans
import co.voik.agesandtheart.locomotion.RailCar
import co.voik.agesandtheart.locomotion.ball.GravityBall
import co.voik.agesandtheart.locomotion.body.Aim
import co.voik.agesandtheart.locomotion.ride.CarFrame
import co.voik.agesandtheart.locomotion.track.Link
import net.minecraft.client.Minecraft
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.network.protocol.game.ServerboundPunchPacket
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.level.Level
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult

/**
 * The span of track this player is mining, by holding the attack button on it: as long as an anchor takes them, or at once
 * building freely, with vanilla's sounds and pause after, and its cracks along the whole of the span.
 */
object TrackMining {
    /** Vanilla's: the ticks before the next thing is mined, and between the sounds of mining. */
    private const val RESTS_FOR = 5
    private const val SOUNDS_EVERY = 4
    private const val STAGES = 10

    private var spanned: Set<BlockPos>? = null
    private var progress = 0.0f
    private var ticks = 0
    private var workedAt = Long.MIN_VALUE

    /** The span last mined through, until the server has taken it up or the button is let go, so it is not mined twice. */
    private var minedThrough: Set<BlockPos>? = null
    private var rest = 0

    /** What the attack button was last pressed on, which is all it works on until it is let go. */
    private enum class Press { NOTHING_YET, TRACK, SOMETHING_ELSE }

    private var press = Press.NOTHING_YET

    /** What the player aimed at when vanilla's own [HitResult] was last looked for, which it is every frame. */
    private var lastHit: HitResult? = null
    private var lastAimed: LookTarget.OfASpan? = null

    /** Whether the attack button, just pressed, is on track, and so is not for vanilla. */
    @JvmStatic
    fun pressed(): Boolean {
        press = when {
            aimedAt() != null -> Press.TRACK
            isOnSomethingElse() -> Press.SOMETHING_ELSE
            else -> Press.NOTHING_YET
        }
        return press == Press.TRACK
    }

    /** Whether the span the attack button would mine is outlined rather than what is behind it. */
    @JvmStatic
    fun isAimedAtTrack(): Boolean = aimedAt() != null

    fun isOutlined(link: Link): Boolean = !Minecraft.getInstance().gui.hud.isHidden && aimedAt()?.link?.spanned == link.spanned

    private fun isOnSomethingElse(): Boolean {
        val hit = Minecraft.getInstance().hitResult
        return hit != null && hit.type != HitResult.Type.MISS
    }

    /** Mines on where the button is held on track, [isAttacking]; false where the tick is vanilla's. */
    @JvmStatic
    fun carriesOn(isAttacking: Boolean): Boolean {
        if (!isAttacking) {
            stop()
            minedThrough = null
            rest = 0
            return false
        }
        if (rest > 0) {
            rest--
            return true
        }
        val aimed = if (press == Press.SOMETHING_ELSE) null else aimedAt()
        if (aimed == null) {
            stop()
            if (press == Press.NOTHING_YET && isOnSomethingElse()) press = Press.SOMETHING_ELSE
            return press == Press.TRACK
        }
        press = Press.TRACK
        if (aimed.link.spanned != minedThrough) mine(aimed)
        return true
    }

    /** Which of vanilla's stages of cracks [link] is mined to; null while it is not being mined. */
    fun stageOf(link: Link, level: Level): Int? {
        // Nothing says so when a screen opens over the mining, so what was last worked a while ago is not being mined.
        val isBeingMined = spanned == link.spanned && level.gameTime - workedAt in 0..1
        return if (isBeingMined) (progress * STAGES).toInt().coerceIn(0, STAGES - 1) else null
    }

    private fun aimedAt(): LookTarget.OfASpan? {
        val hit = Minecraft.getInstance().hitResult
        if (hit !== lastHit) {
            lastHit = hit
            lastAimed = lookedFor()
        }
        return lastAimed
    }

    private fun lookedFor(): LookTarget.OfASpan? {
        val minecraft = Minecraft.getInstance()
        val player = minecraft.player ?: return null
        val level = minecraft.level ?: return null
        val hit = minecraft.hitResult ?: return null
        val isAboard = player.vehicle is RailCar || player.vehicle is GravityBall || CarFrame.carOf(player) != null
        val isBusy = player.isUsingItem || player.isHandsBusy
        val mayMine = player.abilities.mayBuild && !player.isSpectator && !isAboard && !isBusy
        if (!mayMine || hit.type == HitResult.Type.ENTITY) return null
        val partialTick = minecraft.deltaTracker.getGameTimeDeltaPartialTick(true)
        val aim = Aim(player.getEyePosition(partialTick), player.getViewVector(partialTick), player.blockInteractionRange())
        val aimed = MinedSpans.aimedAt(aim, LinesSeen.networkIn(level), level, (hit as? BlockHitResult)?.takeIf { it.type == HitResult.Type.BLOCK })
        // A sword breaks nothing for a player building freely.
        return aimed?.takeIf { player.mainHandItem.canDestroyBlock(ANCHOR, level, BlockPos.containing(it.at), player) }
    }

    private fun mine(aimed: LookTarget.OfASpan) {
        val minecraft = Minecraft.getInstance()
        val player = minecraft.player ?: return
        val level = player.level()
        if (spanned != aimed.link.spanned) {
            // Vanilla may have been part way through a block when the aim came onto the track.
            minecraft.gameMode?.stopDestroyBlock()
            stop()
            spanned = aimed.link.spanned
        }
        val at = BlockPos.containing(aimed.at)
        if (ticks % SOUNDS_EVERY == 0) {
            val sound = MinedSpans.materialOf(aimed.link, LinesSeen.networkIn(level)).soundType
            level.playLocalSound(aimed.at.x, aimed.at.y, aimed.at.z, sound.hitSound, SoundSource.BLOCKS, (sound.volume + 1) / 8, sound.pitch / 2, false)
        }
        swing(player)
        ticks++
        workedAt = level.gameTime
        progress += if (player.hasInfiniteMaterials()) 1.0f else ANCHOR.getDestroyProgress(player, level, at)
        if (progress < 1) return
        sendToServer(MineSpanPayload(aimed.link.from.anchor, aimed.link.to.anchor))
        minedThrough = aimed.link.spanned
        rest = RESTS_FOR
        stop()
    }

    private fun swing(player: LocalPlayer) {
        player.swing(InteractionHand.MAIN_HAND, player.mainHandItem.attackAnimation, false)
        player.connection.send(ServerboundPunchPacket.INSTANCE)
    }

    private fun stop() {
        spanned = null
        progress = 0.0f
        ticks = 0
    }

    private val ANCHOR get() = LocomotionContent.TRACK_ANCHOR_BLOCK.defaultBlockState()
}
