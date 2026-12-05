package co.voik.agesandtheart.client

import co.voik.agesandtheart.age.cataclysm.Blast
import co.voik.agesandtheart.age.cataclysm.Doom
import co.voik.agesandtheart.age.cataclysm.ImpactPhase
import co.voik.agesandtheart.age.cataclysm.ImpactSounds
import co.voik.agesandtheart.client.sound.Carrying
import co.voik.agesandtheart.client.sound.SkyLoop
import net.minecraft.sounds.SoundEvent
import net.minecraft.sounds.SoundSource

/**
 * What an asteroid's end is heard by while it lasts (design §5.3 "The asteroid"), as against the moments [Impacts]
 * plays once: the drone of the approach's last minutes, the roar of its burning, the blast's wind, the firestorm, the wall of ash
 * coming on, the dust and the winter after.
 *
 * Each loop's loudness is worked out every tick from the schedule, so each swells and dies with its part of the end,
 * and a loop stops itself once its part is over. **Heard however deep**, since an end shakes the world: the blast's
 * wind and the firestorm muffled out of the open, the rest not at all, and all of them nearly gone under water.
 */
object ImpactLoops {

    /** One loop of the end: how loud it is at a moment of it, or null where it is not heard at all. */
    private fun loop(sound: SoundEvent, muffled: Float = NOT_MUFFLED, loudnessAt: (Doom, Double) -> Float?) =
        SkyLoop(sound, Carrying.ThroughTheGround(muffled), SoundSource.AMBIENT) { level, _ ->
            Impacts.comingTo(level)?.let { doom -> loudnessAt(doom, level.gameTime.toDouble()) }
        }

    val LOOPS: List<SkyLoop> by lazy {
        listOf(
            loop(ImpactSounds.APPROACH) { doom, time ->
                when (doom.phaseAt(time.toLong())) {
                    ImpactPhase.APPROACH -> {
                        val heardFrom = doom.startOf(ImpactPhase.ENTRY) - APPROACH_HEARD_FOR
                        val swelling = ((time - heardFrom) / APPROACH_HEARD_FOR).coerceIn(0.0, 1.0)
                        if (swelling <= 0.0) null else APPROACH_LOUDEST * squared(swelling)
                    }
                    ImpactPhase.ENTRY -> {
                        APPROACH_LOUDEST * (1.0f - doom.progressThrough(ImpactPhase.ENTRY, time).toFloat())
                    }
                    else -> null
                }
            },
            loop(ImpactSounds.BURNING) { doom, time ->
                if (doom.phaseAt(time.toLong()) != ImpactPhase.ENTRY) null
                else BURNING_LOUDEST * doom.progressThrough(ImpactPhase.ENTRY, time).toFloat()
            },
            loop(ImpactSounds.BLAST_WIND, MUFFLED) { doom, time ->
                Blast.blowingAt(doom, time)?.let { blowing ->
                    val fury = (blowing.fury / FURY_AT_ITS_LOUDEST).coerceAtMost(1.0)
                    (blowing.lying * fury).toFloat()
                }
            },
            loop(ImpactSounds.FIRESTORM, MUFFLED) { doom, time ->
                when (doom.phaseAt(time.toLong())) {
                    ImpactPhase.HEAT, ImpactPhase.DUST -> Impacts.heatAt(doom, time)
                    else -> null
                }
            },
            loop(ImpactSounds.ASH_WALL) { doom, time ->
                val reached = doom.ashReachedAt(time)
                if (reached <= 0.0 || reached >= 1.0) null else ASH_WALL_LOUDEST * reached.toFloat() * reached.toFloat()
            },
            loop(ImpactSounds.DUST) { doom, time ->
                if (doom.phaseAt(time.toLong()) != ImpactPhase.DUST) null else doom.chokeAt(time)
            },
            loop(ImpactSounds.WINTER) { doom, time ->
                if (doom.phaseAt(time.toLong()) != ImpactPhase.AFTER) null else WINTER_LOUDNESS
            },
        )
    }

    private fun squared(value: Double) = (value * value).toFloat()

    private const val MUFFLED = 0.3f
    private const val NOT_MUFFLED = 1.0f
    private const val APPROACH_LOUDEST = 0.8f

    /** How long before its entry the asteroid's drone begins, in ticks: the last two minutes, however long the warning. */
    private const val APPROACH_HEARD_FOR = 2_400.0
    private const val BURNING_LOUDEST = 1.0f
    private const val ASH_WALL_LOUDEST = 1.0f
    private const val WINTER_LOUDNESS = 0.5f

    /** How furious the blast is when its wind is at its loudest: well past a gale's whole. */
    private const val FURY_AT_ITS_LOUDEST = 2.0
}
