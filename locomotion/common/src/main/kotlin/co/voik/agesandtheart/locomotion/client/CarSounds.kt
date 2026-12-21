package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.RailCar
import co.voik.agesandtheart.locomotion.ride.CarFrame
import net.minecraft.client.Minecraft
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance
import net.minecraft.client.resources.sounds.SoundInstance
import net.minecraft.sounds.SoundEvent
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.util.Mth
import net.minecraft.world.entity.player.Player
import java.util.WeakHashMap

/**
 * What a moving car sounds like, a minecart's sounds for now: its rolling heard about it, louder the faster it goes, and
 * inside it for whoever rides in it, seated or standing. Each car's rolling starts as this client first sees it.
 */
object CarSounds {
    private val rolling = WeakHashMap<RailCar, Unit>()
    private var heardInside: RailCar? = null

    fun tick(minecraft: Minecraft) {
        val level = minecraft.level ?: return
        val sounds = minecraft.soundManager
        for (entity in level.entitiesForRendering()) {
            if (entity !is RailCar || entity in rolling) continue
            rolling[entity] = Unit
            sounds.play(Rolling(entity))
        }
        val player = minecraft.player
        val inside = player?.let { it.vehicle as? RailCar ?: CarFrame.carOf(it) }
        if (inside != null && inside !== heardInside) {
            sounds.play(Inside(inside, player, SoundEvents.MINECART_INSIDE, isUnderwater = false))
            sounds.play(Inside(inside, player, SoundEvents.MINECART_INSIDE_UNDERWATER, isUnderwater = true))
        }
        heardInside = inside
    }

    fun forget() {
        rolling.clear()
        heardInside = null
    }

    /** How far [car] moved in its last tick, in blocks. */
    private fun speedOf(car: RailCar): Float {
        val now = car.pose ?: return 0f
        val before = car.poseBefore ?: return 0f
        return now.placeFromFloor().distanceTo(before.placeFromFloor()).toFloat()
    }

    private fun isMoving(car: RailCar, speed: Float): Boolean = speed >= MOVING_AT_LEAST && car.level().tickRateManager().runsNormally()

    /** A car's rolling where it is, as a minecart's is heard. */
    private class Rolling(private val car: RailCar) :
        AbstractTickableSoundInstance(SoundEvents.MINECART_RIDING, SoundSource.NEUTRAL, SoundInstance.createUnseededRandom()) {

        init {
            looping = true
            delay = 0
            volume = 0f
            x = car.x
            y = car.y
            z = car.z
        }

        override fun canStartSilent(): Boolean = true

        override fun tick() {
            if (car.isRemoved) return stop()
            x = car.x
            y = car.y
            z = car.z
            val speed = speedOf(car)
            volume = if (isMoving(car, speed)) Mth.lerp(Mth.clamp(speed, 0f, LOUDEST_AT), 0f, LOUDEST) else 0f
        }
    }

    /** A car heard from inside by [player], for as long as they ride in it; one sound for under water and one for out of it. */
    private class Inside(private val car: RailCar, private val player: Player, sound: SoundEvent, private val isUnderwater: Boolean) :
        AbstractTickableSoundInstance(sound, SoundSource.NEUTRAL, SoundInstance.createUnseededRandom()) {

        init {
            looping = true
            delay = 0
            volume = 0f
            attenuation = SoundInstance.Attenuation.NONE
            relative = true
        }

        override fun canStartSilent(): Boolean = true

        override fun tick() {
            val isStillInside = !car.isRemoved && !player.isRemoved && (player.vehicle === car || CarFrame.carOf(player) === car)
            if (!isStillInside) return stop()
            val speed = speedOf(car)
            val isHeardHere = isUnderwater == player.isUnderWater
            volume = if (isHeardHere && isMoving(car, speed)) Mth.lerp(Mth.clamp(speed, 0f, LOUDEST_AT), 0f, LOUDEST_INSIDE) else 0f
        }
    }

    private const val MOVING_AT_LEAST = 0.01f
    private const val LOUDEST_AT = 0.5f
    private const val LOUDEST = 0.7f
    private const val LOUDEST_INSIDE = 0.75f
}
