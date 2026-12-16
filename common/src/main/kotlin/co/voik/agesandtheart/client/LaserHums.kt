package co.voik.agesandtheart.client

import co.voik.agesandtheart.content.AgeContent
import co.voik.agesandtheart.optics.LightRun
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
 * crystal, higher, louder and wavering when it burns. Started for whatever shines an armed laser, and stopping itself
 * once it does not, or is gone.
 */
object LaserHums {

    private val humming = WeakHashMap<Any, WeakReference<Hum>>()

    /** Called each client tick for each block the client holds that shines a laser. */
    fun <T> tick(shining: T) where T : BlockEntity, T : ShinesABeam {
        // Held weakly by its own hum, or the hum would keep the block for as long as it was remembered by it.
        val held = WeakReference(shining)
        tick(shining, shining.path.segments) { held.get()?.takeUnless { it.isRemoved }?.path?.segments.orEmpty() }
    }

    /** The same for anything that shines [runs] now, and [runsThen] as it goes on, which is none once it is gone. */
    fun tick(shining: Any, runs: List<LightRun>, runsThen: () -> List<LightRun>) {
        val nearest = nearestArmed(runs) ?: return
        val isGoing = humming[shining]?.get()?.isStopped == false
        if (!isGoing) humming[shining] = WeakReference(Hum(nearest, runsThen).also(Minecraft.getInstance().soundManager::play))
    }

    private fun isArmed(run: LightRun): Boolean = !run.diffuse && run.harm > 0f

    /** The point of the armed ones of [runs] nearest the camera, or null where none is. */
    private fun nearestArmed(runs: List<LightRun>): Vec3? {
        val camera = Minecraft.getInstance().gameRenderer.mainCamera().position()
        return runs.filter(::isArmed).map { nearestOn(it, camera) }.minByOrNull { it.distanceToSqr(camera) }
    }

    private fun nearestOn(run: LightRun, point: Vec3): Vec3 {
        val (start, end) = run.ends()
        val line = end.subtract(start)
        val share = point.subtract(start).dot(line) / line.lengthSqr().coerceAtLeast(SHORTEST)
        return start.lerp(end, share.coerceIn(0.0, 1.0))
    }

    private class Hum(from: Vec3, private val runsThen: () -> List<LightRun>) :
        AbstractTickableSoundInstance(AgeContent.LASER_HUM, SoundSource.BLOCKS, RandomSource.create()) {

        private var ticks = 0

        init {
            looping = true
            delay = 0
            volume = QUIETEST
            standAt(from)
        }

        override fun tick() {
            ticks++
            val runs = runsThen()
            standAt(nearestArmed(runs) ?: return stop())
            val burns = runs.any { isArmed(it) && it.burns }
            val waver = if (burns) BURNING_WAVER * kotlin.math.sin(ticks * WAVER_SPEED).toFloat() else 0f
            volume = if (burns) BURNING_VOLUME else ARMED_VOLUME
            pitch = (if (burns) BURNING_PITCH else ARMED_PITCH) + waver
        }

        private fun standAt(point: Vec3) {
            x = point.x
            y = point.y
            z = point.z
        }
    }

    private const val SHORTEST = 1.0e-6
    private const val QUIETEST = 0.01f
    private const val ARMED_VOLUME = 0.5f
    private const val BURNING_VOLUME = 0.9f
    private const val ARMED_PITCH = 1.0f
    private const val BURNING_PITCH = 1.35f
    private const val BURNING_WAVER = 0.08f
    private const val WAVER_SPEED = 0.7
}
