package co.voik.agesandtheart.age.phenomena

import co.voik.agesandtheart.age.AgeRecipe
import co.voik.agesandtheart.age.Ladder
import co.voik.agesandtheart.age.Manifestation
import co.voik.agesandtheart.age.Spending
import co.voik.agesandtheart.age.SpendingSetting
import co.voik.agesandtheart.age.aspect.Phenomenon
import co.voik.agesandtheart.age.cataclysm.Cataclysms
import co.voik.agesandtheart.datapack.PerReload
import co.voik.agesandtheart.generation.Ages
import com.google.common.collect.MapMaker
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel

/** The stretch of the game's clock a collapse runs its course over, from [begins] to [ends]. */
data class CollapseCourse(val begins: Long, val ends: Long) {

    /** When it is [share] of the way through. */
    fun timeAt(share: Double): Long = begins + ((ends - begins) * share).toLong()

    /** How far through it [time] is, from nought to one; one after it, however long after. */
    fun progressAt(time: Long): Double = when {
        time < begins -> NOT_BEGUN
        time >= ends -> RUN
        else -> (time - begins).toDouble() / (ends - begins)
    }

    private companion object {
        const val NOT_BEGUN = 0.0
        const val RUN = 1.0
    }
}

/**
 * How hard an Age's phenomena come (design §5.3 "The climb"): as hard as its instability [bought], and in a collapsing
 * Age climbing from there to their strongest over the first half of the collapse's [course]. Then come the ones they
 * have [brought] ([CollapseTable]), climbing over the second half.
 *
 * **Derived from the clock and never counted**, so nothing is stored and an Age left alone has climbed as far as one
 * that was watched.
 *
 * **Only the phenomena read it.** The land, the sky, the danger rating, the wounds and which end is coming go by what
 * was bought, since none of them may change as an Age is stood in.
 */
data class Escalation(val bought: Spending, val course: CollapseCourse?, val brought: Set<Manifestation> = emptySet()) {

    private val rolled = rolledIn(bought)
    private val broughtAt = course?.timeAt(CLIMBED_BY) ?: NEVER

    /** How far what was rolled has climbed at [time], from nought to one: nought for ever where nothing collapses. */
    fun climbAt(time: Long): Double {
        val through = course?.progressAt(time) ?: return NONE
        return (through / CLIMBED_BY).coerceAtMost(WHOLLY)
    }

    /** How far what was brought has climbed at [time], from nought as it comes to one as the collapse ends. */
    private fun broughtClimbAt(time: Long): Double {
        val through = course?.progressAt(time) ?: return NONE
        return ((through - CLIMBED_BY) / (WHOLLY - CLIMBED_BY)).coerceIn(NONE, WHOLLY)
    }

    /** What has been brought by [time], and does not let up from then on. */
    fun broughtBy(time: Long): Set<Manifestation> = if (time > broughtAt) brought else emptySet()

    /**
     * How much of [manifestation] has come in at [time], from nought to one: all of one that was always there, and half
     * a minute of rising for one brought, so that none is there all at once.
     */
    fun arrivedAt(manifestation: Manifestation, time: Long): Double {
        if (manifestation !in brought) return WHOLLY
        return ((time - broughtAt).toDouble() / ARRIVES_OVER).coerceIn(NONE, WHOLLY)
    }

    /** What the phenomena go by at [time]: what was bought, raised as far as it has climbed, and what was brought. */
    fun at(time: Long): Spending {
        val climb = climbAt(time)
        if (climb <= NONE) return bought
        return bought.raised(rolled.associateWith { climb } + broughtBy(time).associateWith { broughtClimbAt(time) })
    }

    companion object {
        /** What instability inflicts that climbs: every phenomenon but the deluge, which costs a server the most. */
        val CLIMBS: Set<Manifestation> = Phenomenon.entries.mapNotNull { it.inflictedBy }.toSet() - Manifestation.DELUGE

        private fun rolledIn(bought: Spending): Set<Manifestation> = CLIMBS.filterTo(mutableSetOf()) { bought.bought(it) > 0 }

        /** How far through the collapse everything it rolled is at its strongest, and brings what it brings. */
        private const val CLIMBED_BY = 0.5

        /** How long a collapse with no end coming takes to run its course, from the bind: five minutes. */
        private const val COURSE_WITH_NO_END = 6000L

        /** Half a minute, as a gale's own rise is. */
        private const val ARRIVES_OVER = 600.0
        private const val NEVER = Long.MAX_VALUE
        private const val NONE = 0.0
        private const val WHOLLY = 1.0

        fun of(server: MinecraftServer, recipe: AgeRecipe): Escalation {
            val bought = Spending.of(server, recipe)
            val isCollapsing = bought.bought(Manifestation.COLLAPSE) > 0
            if (!isCollapsing) return Escalation(bought, course = null)
            val brought = broughtInto.of(server).computeIfAbsent(recipe) { broughtIn(server, it, bought) }
            return Escalation(bought, courseOf(server, recipe), brought)
        }

        /** What each collapsing Age brings, by its recipe as one object: every tick asks. */
        private val broughtInto = PerReload { MapMaker().weakKeys().makeMap<AgeRecipe, Set<Manifestation>>() }

        /** What [recipe]'s collapse brings. What its book wrote is there already, so it is never brought. */
        private fun broughtIn(server: MinecraftServer, recipe: AgeRecipe, bought: Spending): Set<Manifestation> {
            val setting = SpendingSetting.of(server, recipe.composition, recipe.template, recipe.seed, recipe.generatorVersion)
            val written = recipe.composition?.let(Happenings::claimsIn).orEmpty()
                .mapNotNull { Phenomenon.named(it.value)?.inflictedBy }
            val rolled = rolledIn(bought)
            return CollapseTable.of(server).broughtBy(rolled, rolled + written, setting, Ladder.list(server))
        }

        /** The same for [level], and nothing at all for anywhere that is not an Age. */
        fun over(level: ServerLevel): Escalation {
            val recipe = Ages.recipeOf(level) ?: return Escalation(Spending.NOTHING, course = null)
            return of(level.server, recipe)
        }

        /** Up to the strike where an end is coming, and counted from the bind where none is. */
        private fun courseOf(server: MinecraftServer, recipe: AgeRecipe): CollapseCourse? {
            val doom = Cataclysms.of(server, recipe)
            if (doom != null) return CollapseCourse(doom.startsAt, doom.impactAt)
            if (recipe.writtenAt == AgeRecipe.NOT_YET_WRITTEN) return null
            return CollapseCourse(recipe.writtenAt, recipe.writtenAt + COURSE_WITH_NO_END)
        }
    }
}
