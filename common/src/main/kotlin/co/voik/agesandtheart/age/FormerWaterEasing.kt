package co.voik.agesandtheart.age

import co.voik.agesandtheart.age.aspect.Aspect
import co.voik.agesandtheart.age.aspect.Options
import co.voik.agesandtheart.age.aspect.Parameter
import co.voik.agesandtheart.age.aspect.Terrain

/**
 * Ages written before generator 31, when a landform's own water under its sea was lifted with the ground near a seam,
 * held to that: every landform is marked [Terrain.FORMER_WATER_EASING], so the chunks it generates next still meet the
 * ones it has. Only where there is more than one landform, since a lone one is never eased.
 */
object FormerWaterEasing {
    const val LAST_GENERATOR_OF_THE_FORMER_WATER_EASING = 30

    fun carriedOver(world: AgeWorld): AgeWorld = when (world) {
        is AgeWorld.Composed -> AgeWorld.Composed(carriedOver(world.composition))
        is AgeWorld.Bespoke -> world
    }

    fun carriedOver(composition: AgeComposition): AgeComposition {
        if (composition.terrains.size <= 1) return composition
        val members = composition.membersIn(Aspect.TERRAIN)
        val marked = composition.options.expanded(Aspect.TERRAIN, members).map { options ->
            Options(options.chosen + (Terrain.FORMER_WATER_EASING.name to listOf(Parameter.TRUE)))
        }
        return composition.copy(options = composition.options.with(Aspect.TERRAIN, marked))
    }
}
