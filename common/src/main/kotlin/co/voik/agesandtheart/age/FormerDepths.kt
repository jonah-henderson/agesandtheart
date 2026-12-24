package co.voik.agesandtheart.age

import co.voik.agesandtheart.age.aspect.Aspect
import co.voik.agesandtheart.age.aspect.Parameter
import co.voik.agesandtheart.age.aspect.Sea

/**
 * Ages written before generator 32, when a deep sea stood as far up as its depth drew and only over landforms with a sea of
 * their own, held to that: the sea is marked [Sea.FORMER_DEPTHS], so the chunks it generates next still meet the ones it
 * has. Only where a depth is written.
 */
object FormerDepths {
    const val LAST_GENERATOR_OF_THE_FORMER_DEPTHS = 31

    fun carriedOver(world: AgeWorld): AgeWorld = when (world) {
        is AgeWorld.Composed -> AgeWorld.Composed(carriedOver(world.composition))
        is AgeWorld.Bespoke -> world
    }

    fun carriedOver(composition: AgeComposition): AgeComposition {
        val depthWritten = Sea.DEPTH.name in composition.optionsFor(Aspect.SEA).chosen
        if (!depthWritten) return composition
        return composition.withOptions(Aspect.SEA, Sea.FORMER_DEPTHS.name, listOf(Parameter.TRUE))
    }
}
