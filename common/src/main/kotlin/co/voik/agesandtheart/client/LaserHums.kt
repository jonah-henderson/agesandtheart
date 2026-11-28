package co.voik.agesandtheart.client

import co.voik.agesandtheart.content.AgeContent
import co.voik.agesandtheart.optics.BeamSegment
import co.voik.agesandtheart.optics.ShinesABeam
import net.minecraft.client.Minecraft
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance
import net.minecraft.sounds.SoundSource
import net.minecraft.util.RandomSource
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.phys.Vec3
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/**
 * The electric hum of an armed laser, heard from the nearest point of its armed runs: low and steady armed by plain
 * crystal, higher, louder and wavering when it burns. Started for a shining block whose laser is armed, and stopping
 * itself once it is not, or the block is gone.
 */
object LaserHums {

    private val humming = WeakHashMap<BlockEntity, WeakReference<Hum<*>>>()

    /** Called each client tick for each block the client holds that shines a laser. */
    fun <T> tick(shining: T) where T : BlockEntity, T : ShinesABeam {
        if (shining.path.segments.none(::isArmed)) return
        val isGoing = humming[shining]?.get()?.isStopped == false
        if (!isGoing) humming[shining] = WeakReference(Hum(shining).also(Minecraft.getInstance().soundManager::play))
    }

    private fun isArmed(segment: BeamSegment): Boolean = !segment.diffuse && segment.harm > 0f

    private class Hum<T>(private val shining: T) :
        AbstractTickableSoundInstance(AgeContent.LASER_HUM, SoundSource.BLOCKS, RandomSource.create())
        where T : BlockEntity, T : ShinesABeam {

        private var ticks = 0

        init {
            looping = true
            delay = 0
            volume = QUIETEST
            follow()
        }

        override fun tick() {
            ticks++
            val armed = shining.path.segments.filter(::isArmed)
            if (shining.isRemoved || armed.isEmpty()) return stop()
            val burns = armed.any(BeamSegment::burns)
            val waver = if (burns) BURNING_WAVER * kotlin.math.sin(ticks * WAVER_SPEED).toFloat() else 0f
            volume = if (burns) BURNING_VOLUME else ARMED_VOLUME
            pitch = (if (burns) BURNING_PITCH else ARMED_PITCH) + waver
            follow()
        }

        /** Stands the sound at the point of the armed runs nearest the camera. */
        private fun follow() {
            val camera = Minecraft.getInstance().gameRenderer.mainCamera().position()
            val nearest = shining.path.segments.filter(::isArmed).map { nearestOn(it, camera) }
                .minByOrNull { it.distanceToSqr(camera) } ?: Vec3.atCenterOf(shining.blockPos)
            x = nearest.x
            y = nearest.y
            z = nearest.z
        }

        private fun nearestOn(segment: BeamSegment, point: Vec3): Vec3 {
            val direction = Vec3.atLowerCornerOf(segment.direction.unitVec3i)
            val start = Vec3.atCenterOf(segment.from).add(direction.scale(segment.shiftedStart.toDouble()))
            val along = point.subtract(start).dot(direction).coerceIn(0.0, segment.length.toDouble())
            return start.add(direction.scale(along))
        }
    }

    private const val QUIETEST = 0.01f
    private const val ARMED_VOLUME = 0.5f
    private const val BURNING_VOLUME = 0.9f
    private const val ARMED_PITCH = 1.0f
    private const val BURNING_PITCH = 1.35f
    private const val BURNING_WAVER = 0.08f
    private const val WAVER_SPEED = 0.7
}
