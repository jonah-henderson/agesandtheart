package co.voik.agesandtheart.age

import co.voik.agesandtheart.age.aspect.Aspect
import co.voik.agesandtheart.age.aspect.Atmosphere
import co.voik.agesandtheart.age.aspect.Options
import co.voik.agesandtheart.age.aspect.Parameter
import co.voik.agesandtheart.age.aspect.Sky

/**
 * Ages written before generator 37, when a template wrote its sky down as colours of ours: the End's as a black sky and
 * purple air. Told whose sky and whose air they have instead, so an End Age has the End's own, and the colours the
 * template wrote are taken off. A book that wrote those same two words over the End is not told apart from one that wrote
 * nothing, and has the End's sky as well.
 */
object FormerTemplateSkies {
    const val LAST_GENERATOR_OF_THE_PAINTED_END = 36

    private const val THE_ENDS_FORMER_SKY = "black"
    private const val THE_ENDS_FORMER_AIR = "purple"

    fun carriedOver(world: AgeWorld, template: AgeTemplate): AgeWorld = when (world) {
        is AgeWorld.Composed -> AgeWorld.Composed(carriedOver(world.composition, template))
        is AgeWorld.Bespoke -> world
    }

    fun carriedOver(composition: AgeComposition, template: AgeTemplate): AgeComposition {
        if (template == AgeTemplate.ORDINARY) return composition
        val unpainted = if (template != AgeTemplate.DARK_VOID) composition else composition
            .without(Aspect.SKY, Atmosphere.SKY, THE_ENDS_FORMER_SKY)
            .without(Aspect.AIR, Atmosphere.FOG, THE_ENDS_FORMER_AIR)
        return unpainted
            .withOptions(Aspect.SKY, Sky.WORLD.name, listOf(template.ownRock.key))
            .withOptions(Aspect.AIR, Atmosphere.WORLD.name, listOf(template.ownRock.key))
    }

    /** This composition with [parameter] unsaid wherever [value] alone was said of it. */
    private fun AgeComposition.without(aspect: Aspect, parameter: Parameter, value: String): AgeComposition {
        val said = options.allOf(aspect).map { member ->
            if (member.chosen[parameter.name] == listOf(value)) Options(member.chosen - parameter.name) else member
        }
        return copy(options = options.with(aspect, said))
    }
}
