package co.voik.agesandtheart.client.sound

import co.voik.agesandtheart.client.Gales
import co.voik.agesandtheart.client.ImpactLoops
import co.voik.agesandtheart.client.PlainWind
import co.voik.agesandtheart.client.Tornadoes
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.player.LocalPlayer
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance
import net.minecraft.sounds.SoundEvent
import net.minecraft.sounds.SoundSource
import net.minecraft.util.RandomSource

/**
 * One sound of an Age's sky, looping for as long as [loudness] says it is heard at all: how loud it is before cover
 * takes its share, or null where it is not called for. How cover takes that share is [carrying]'s, the same for
 * every sound carried alike.
 */
class SkyLoop(
    val sound: SoundEvent,
    val carrying: Carrying,
    val source: SoundSource = SoundSource.WEATHER,
    val pitch: (ClientLevel) -> Float = { AS_RECORDED },
    val loudness: (ClientLevel, LocalPlayer) -> Float?,
)

/**
 * **Every sound the sky of an Age makes, heard from one place**: each phenomenon says what it sounds like and how loud
 * ([SkyLoop]), and this keeps each playing while it is called for and heard as its [Carrying] says, so how the sky is
 * heard under cover is settled once for all of them. A new sound of the sky is one more entry in [loops].
 *
 * Sounds that come from a place in the world rather than from the sky, a meteor striking or the surf, are played
 * where they are and left to the distance.
 */
object SkySounds {

    private val loops: List<SkyLoop> by lazy { Gales.LOOPS + PlainWind.LOOPS + Tornadoes.LOOPS + ImpactLoops.LOOPS }

    private val playing = HashMap<SkyLoop, Playing>()

    /** Starts whichever loops are called for and not already going. Each keeps itself after that, and stops itself. */
    fun hear(client: Minecraft) {
        val level = client.level ?: return
        val player = client.player ?: return
        for (loop in loops) {
            val isCalledFor = loop.loudness(level, player) != null
            val isGoing = playing[loop]?.isStopped == false
            if (isCalledFor && !isGoing) playing[loop] = Playing(loop).also(client.soundManager::play)
        }
    }

    /** [sound] played once where [player] stands, as loud as [loudness] once cover has taken its share. */
    fun once(
        level: ClientLevel,
        player: LocalPlayer,
        sound: SoundEvent,
        loudness: Float,
        carrying: Carrying,
        pitch: Float,
    ) {
        val heard = loudness * Listener.shareOf(carrying, level, player)
        if (heard <= SILENT) return
        level.playLocalSound(player.x, player.y, player.z, sound, SoundSource.WEATHER, heard, pitch, false)
    }

    /** For a client leaving a server: every loop goes with it. */
    fun forget() {
        playing.clear()
        Listener.forget()
    }

    /** One loop playing, as loud each tick as it is heard, and stopping itself once it is no longer called for. */
    private class Playing(private val loop: SkyLoop) :
        AbstractTickableSoundInstance(loop.sound, loop.source, RandomSource.create()) {

        init {
            looping = true
            delay = 0
            relative = true
            volume = SILENT
        }

        /** Started silent, so a loop fades up from nothing where it is not heard yet. */
        override fun canStartSilent(): Boolean = true

        override fun tick() {
            val client = Minecraft.getInstance()
            val level = client.level ?: return stop()
            val player = client.player ?: return stop()
            val loudness = loop.loudness(level, player) ?: return stop()
            volume = (loudness * Listener.shareOf(loop.carrying, level, player)).coerceIn(SILENT, ALL_OF_IT)
            pitch = loop.pitch(level)
        }
    }

    private const val SILENT = 0.0f
    private const val ALL_OF_IT = 1.0f
}

private const val AS_RECORDED = 1.0f
