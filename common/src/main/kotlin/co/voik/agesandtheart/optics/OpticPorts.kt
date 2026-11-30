package co.voik.agesandtheart.optics

import co.voik.agesandtheart.optics.ReflectorBlock.Mirror
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.util.RandomSource
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3

/**
 * Which faces of a splitter or merger take light in and which send it out: the one rule a merger takes light by, the
 * arrows drawn at a splitter's, and the fizzle where light meets a face of an optical block that takes none.
 *
 * A splitter takes light in at its straight face, where its lens is, and sends it out of the face opposite and its
 * turned face; a merger takes light in at the two inputs its [Focusing] puts about its straight face, and sends it out
 * of its straight face.
 */
object OpticPorts {

    /** A face that takes light in, or sends it out. */
    data class Port(val face: Direction, val takesIn: Boolean)

    fun ofSplitter(faces: Mirror): List<Port> =
        listOf(Port(faces.first, takesIn = true), Port(faces.first.opposite, takesIn = false), Port(faces.second, takesIn = false))

    fun ofMerger(faces: Mirror, inverted: Boolean, focusing: Focusing): List<Port> {
        val inputs = BeamMergerBlock.inputsOf(faces, inverted, focusing).map { Port(it, takesIn = true) }
        return inputs + Port(faces.first, takesIn = false)
    }

    /** The ports of the splitter or merger [state] is, or none for any other block. */
    fun of(state: BlockState): List<Port> = when (state.block) {
        is BeamSplitterBlock -> ofSplitter(state.getValue(HalfSilvered.FACES))
        is BeamMergerBlock -> {
            val faces = state.getValue(HalfSilvered.FACES)
            ofMerger(faces, state.getValue(ReflectorBlock.INVERTED), BeamMergerBlock.focusing(state))
        }
        else -> emptyList()
    }

    /**
     * Whether light travelling [travelling] into a reflector, splitter, merger or receiver in [state] meets a face that
     * takes none.
     */
    fun refuses(state: BlockState, travelling: Direction): Boolean = when (state.block) {
        is ReflectorBlock -> ReflectorBlock.turn(state, travelling) == null
        is BeamReceiverBlock -> !BeamReceiverBlock.takesBeamTravelling(state, travelling)
        is BeamSplitterBlock, is BeamMergerBlock -> !takesLightFrom(of(state), travelling)
        else -> false
    }

    /** Whether light travelling [travelling] comes in at one of [ports] that takes it. */
    fun takesLightFrom(ports: List<Port>, travelling: Direction): Boolean = ports.any { it.takesIn && it.face == travelling.opposite }

    /**
     * On the client: smoke, and sparks where it is armed, at every end of [path] that meets a face of an optical block
     * that takes no light, so light sent into the wrong face is seen to stop there.
     */
    fun fizzleAt(level: Level, path: BeamPath, random: RandomSource) {
        if (level.gameTime % FIZZLES_EVERY != 0L) return
        for (segment in path.segments) {
            val along = Vec3.atLowerCornerOf(segment.direction.unitVec3i)
            val end = Vec3.atCenterOf(segment.from).add(along.scale((segment.shiftedStart + segment.length).toDouble()))
            val met = BlockPos.containing(end.add(along.scale(INTO_WHAT_IT_MEETS)))
            if (!refuses(level.getBlockState(met), segment.direction)) continue
            val at = end.subtract(along.scale(OFF_THE_FACE))
            repeat(SMOKE_PUFFS) {
                level.addParticle(ParticleTypes.SMOKE, at.x, at.y, at.z, jitter(random), RISES, jitter(random))
            }
            if (segment.harm > 0f) level.addParticle(ParticleTypes.ELECTRIC_SPARK, at.x, at.y, at.z, jitter(random), jitter(random), jitter(random))
        }
    }

    private fun jitter(random: RandomSource): Double = (random.nextDouble() - HALF) * DRIFT

    private const val FIZZLES_EVERY = 4L
    private const val SMOKE_PUFFS = 2
    private const val RISES = 0.02
    private const val DRIFT = 0.04
    private const val OFF_THE_FACE = 0.1
    private const val HALF = 0.5

    /** Far enough past a beam's end to be inside what it met, whether it ends at a face or in a block's middle. */
    private const val INTO_WHAT_IT_MEETS = 0.25
}
