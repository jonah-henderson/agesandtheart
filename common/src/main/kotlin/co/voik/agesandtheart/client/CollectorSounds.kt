package co.voik.agesandtheart.client

import co.voik.agesandtheart.optics.CollectorSound
import co.voik.agesandtheart.optics.DishPose
import co.voik.agesandtheart.optics.Optics
import co.voik.agesandtheart.optics.SunlightCollectorBlockEntity
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance
import net.minecraft.sounds.SoundSource
import net.minecraft.util.RandomSource
import java.util.WeakHashMap

/**
 * What a sunlight collector sounds like as its dish unfolds and folds, heard each time its renderer works out the dish
 * ([DishPose]): one servo for as long as its neck, leaves, incline, tilt or turn is driven ([ServoSound]), and each
 * leaf locking as it comes fully out.
 */
object CollectorSounds {

    /** When each collector was last seen driving, and its servo while that plays. Forgotten with the collector. */
    private class Heard(var lastDrivenNanos: Long, var servo: ServoSound?)

    private val heard = WeakHashMap<SunlightCollectorBlockEntity, Heard>()

    fun heard(collector: SunlightCollectorBlockEntity, dish: DishPose, level: ClientLevel) {
        val was = heard.getOrPut(collector) { Heard(lastDrivenNanos = 0L, servo = null) }
        if (dish.driving) {
            was.lastDrivenNanos = System.nanoTime()
            val isServoRunning = was.servo?.isStopped == false
            if (!isServoRunning) was.servo = ServoSound(collector).also(Minecraft.getInstance().soundManager::play)
        }
        for (sound in dish.sounds) {
            val event = when (sound) {
                CollectorSound.LOCK -> Optics.COLLECTOR_LOCK_SOUND
            }
            val at = collector.blockPos
            level.playLocalSound(at.x + MIDDLE, at.y + DISH_HEIGHT, at.z + MIDDLE, event, SoundSource.BLOCKS, 1f, 1f, false)
        }
    }

    private fun isDriving(collector: SunlightCollectorBlockEntity): Boolean {
        val lastDriven = heard[collector]?.lastDrivenNanos ?: return false
        return System.nanoTime() - lastDriven < STILL_DRIVING_NANOS
    }

    /**
     * A collector's servo, looping while it is driven: fading in over [FADE_TICKS], since the loop starts at full
     * strength, and out over as many once it stops.
     */
    private class ServoSound(private val collector: SunlightCollectorBlockEntity) :
        AbstractTickableSoundInstance(Optics.COLLECTOR_SERVO_SOUND, SoundSource.BLOCKS, RandomSource.create()) {

        private var isFading = false

        init {
            looping = true
            volume = 0f
            delay = 0
            val at = collector.blockPos
            x = at.x + MIDDLE
            y = at.y + DISH_HEIGHT
            z = at.z + MIDDLE
        }

        /** It starts at no volume to fade in, which vanilla would otherwise not play at all. */
        override fun canStartSilent(): Boolean = true

        override fun tick() {
            if (collector.isRemoved) return stop()
            isFading = isFading || !isDriving(collector)
            volume = if (isFading) volume - 1.0f / FADE_TICKS else minOf(1.0f, volume + 1.0f / FADE_TICKS)
            if (isFading && volume <= 0.0f) stop()
        }
    }

    private const val MIDDLE = 0.5
    private const val DISH_HEIGHT = 1.5
    private const val FADE_TICKS = 2

    /** How long after the renderer last saw it driving a collector is taken to be driving still, between frames. */
    private const val STILL_DRIVING_NANOS = 100_000_000L
}
