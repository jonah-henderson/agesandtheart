package co.voik.agesandtheart.optics

import co.voik.agesandtheart.content.RimeColour
import co.voik.agesandtheart.mixin.MobSunProtectionInvoker
import kotlin.math.pow
import net.minecraft.server.level.ServerLevel
import net.minecraft.tags.EntityTypeTags
import net.minecraft.world.entity.Mob
import net.minecraft.world.phys.AABB

/**
 * Sunlight carried by a beam (design §7.4): white light at full strength or more burns what daylight burns, as daylight
 * does, sky or no sky. What it wears against the sun takes the burn instead, and water, rain and powder snow keep it
 * from catching.
 */
object Daylight {
    /** Vanilla's chance a tick in full daylight: `(1 - 0.4) * 2` in 30. */
    private const val CATCHES_A_TICK = 0.04

    private const val ALIGHT_FOR_SECONDS = 8f
    private const val MOST_WEAR_A_BURN = 2
    private const val REACHES_PAST_ITS_LINE = 0.25

    fun isDaylight(light: Light): Boolean = light.colour == RimeColour.WHITE && light.isStrongEnough

    /** Burns what daylight burns standing in a daylight run of [path], for one tick. */
    fun burnAlong(level: ServerLevel, path: BeamPath) {
        for (segment in path.segments) {
            if (!segment.daylight) continue
            val (start, end) = segment.ends()
            burnIn(level, AABB(start, end).inflate(REACHES_PAST_ITS_LINE), ticks = 1) { true }
        }
    }

    /** Burns what daylight burns within [bounds] and [isLit], as [ticks] ticks in daylight would. */
    fun burnIn(level: ServerLevel, bounds: AABB, ticks: Long, isLit: (Mob) -> Boolean) {
        val chance = 1.0 - (1.0 - CATCHES_A_TICK).pow(ticks.toDouble())
        for (creature in level.getEntitiesOfClass(Mob::class.java, bounds) { burnsInDaylight(it) && isLit(it) }) {
            if (level.random.nextDouble() < chance) burn(level, creature)
        }
    }

    private fun burnsInDaylight(creature: Mob): Boolean {
        val isKeptFromCatching = creature.isInWaterOrRain || creature.isInPowderSnow || creature.wasInPowderSnow
        return creature.isAlive && creature.`is`(EntityTypeTags.BURN_IN_DAYLIGHT) && !isKeptFromCatching
    }

    private fun burn(level: ServerLevel, creature: Mob) {
        val slot = (creature as MobSunProtectionInvoker).`agesandtheart$sunProtectionSlot`()
        val worn = creature.getItemBySlot(slot)
        when {
            worn.isEmpty -> creature.igniteForSeconds(ALIGHT_FOR_SECONDS)
            worn.isDamageableItem -> worn.hurtAndBreak(level.random.nextInt(MOST_WEAR_A_BURN), creature, slot)
        }
    }
}
