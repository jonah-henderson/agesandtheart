package co.voik.agesandtheart.age.phenomena

import co.voik.agesandtheart.age.AgeRecipe
import co.voik.agesandtheart.age.Manifestation
import co.voik.agesandtheart.age.Spending
import co.voik.agesandtheart.age.aspect.Phenomenon
import co.voik.agesandtheart.age.cataclysm.Cataclysms
import co.voik.agesandtheart.generation.Ages
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel

/** The stretch of the game's clock a collapse runs its course over, from [begins] to [ends]. */
data class CollapseCourse(val begins: Long, val ends: Long) {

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
 * Age climbing from there to their strongest over the first half of the collapse's [course].
 *
 * **Derived from the clock and never counted**, so nothing is stored and an Age left alone has climbed as far as one
 * that was watched.
 *
 * **Only the phenomena read it.** The land, the sky, the danger rating, the wounds and which end is coming go by what
 * was bought, since none of them may change as an Age is stood in.
 */
data class Escalation(val bought: Spending, val course: CollapseCourse?) {

    private val climbing = CLIMBS.filterTo(mutableSetOf()) { bought.bought(it) > 0 }

    /** How far the phenomena have climbed at [time], from nought to one: nought for ever where nothing collapses. */
    fun climbAt(time: Long): Double {
        val through = course?.progressAt(time) ?: return NONE
        return (through / CLIMBED_BY).coerceAtMost(WHOLLY)
    }

    /** What the phenomena go by at [time]: what was bought, raised as far as it has climbed. */
    fun at(time: Long): Spending = bought.raised(climbing, climbAt(time))

    companion object {
        /** What instability inflicts that climbs: every phenomenon but the deluge, which costs a server the most. */
        private val CLIMBS = Phenomenon.entries.mapNotNull { it.inflictedBy } - Manifestation.DELUGE

        /** How far through the collapse everything it rolled is at its strongest. */
        private const val CLIMBED_BY = 0.5

        /** How long a collapse with no end coming takes to run its course, from the bind: five minutes. */
        private const val COURSE_WITH_NO_END = 6000L

        private const val NONE = 0.0
        private const val WHOLLY = 1.0

        fun of(server: MinecraftServer, recipe: AgeRecipe): Escalation {
            val bought = Spending.of(server, recipe)
            val isCollapsing = bought.bought(Manifestation.COLLAPSE) > 0
            return Escalation(bought, if (isCollapsing) courseOf(server, recipe) else null)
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
