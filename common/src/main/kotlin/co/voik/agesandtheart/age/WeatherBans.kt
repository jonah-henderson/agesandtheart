package co.voik.agesandtheart.age

import co.voik.agesandtheart.age.aspect.Phenomenon

/**
 * What a ban keeps the weather from doing (Jonah, 2026-12-28). `no snow` takes the block out of what an Age generates and
 * keeps any from falling; `no snowfall` leaves what it generates and only keeps any from falling; `no ice` keeps water
 * from freezing over. **With no snow falling no blizzard blows**, whatever would have brought one.
 */
object WeatherBans {

    /** What `no snowfall` bans: no block, so nothing generated is held to it. */
    const val SNOWFALL = "agesandtheart:snowfall"

    private const val SNOW = "minecraft:snow"
    private const val ICE = "minecraft:ice"

    fun letSnowFall(banned: Set<String>): Boolean = SNOW !in banned && SNOWFALL !in banned

    fun letWaterFreeze(banned: Set<String>): Boolean = ICE !in banned

    /** Whether banning [block] keeps the phenomenon of [key] from ever blowing. */
    fun rulesOut(block: String, key: String): Boolean = key == Phenomenon.BLIZZARD.key && !letSnowFall(setOf(block))
}
