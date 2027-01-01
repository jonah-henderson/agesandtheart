package co.voik.agesandtheart.age.aspect

import net.minecraft.world.attribute.EnvironmentAttribute
import net.minecraft.world.attribute.EnvironmentAttributeMap
import net.minecraft.world.attribute.EnvironmentAttributeSystem
import net.minecraft.world.attribute.EnvironmentAttributes

/**
 * **What an Age takes from one of vanilla's worlds**, laid under whatever its book said: the air of the world it says
 * ([Atmosphere.worldOf]), and the rules of the one it was written over, which no word but the template's brings (Jonah).
 *
 * Neither could simply be read where it was wanted: a runtime level wears a
 * `DimensionType` written before it existed, and ours are shared — every roofed Age wears the same one, so
 * the nether's fog distances cannot be baked into it without giving them to a sealed overworld Age too.
 *
 * So the world is **named** rather than copied. One `ResourceKey<DimensionType>` crosses on the level's
 * look ([co.voik.ephemeris.sky.LevelLook.airFrom]) and both sides resolve it from a registry they already
 * have. No number of vanilla's is ever written down here.
 *
 * **Only what a world answers for, never what a place does.** These layers go on *above* the biomes —
 * that is where the seam is on both sides — so anything a biome might have said would be overruled by one
 * flat answer for the whole Age, which is the bug that flattened the nether's crimson and warped fog twice
 * over. Measured against 26.1.2's sixty-five biomes: between them they set fog colour, sky colour, the
 * water fog colour and distance, ambient particles, two gameplay switches and their audio, and **nothing
 * below**. Adding to these lists means checking that again.
 */
object BorrowedAir {

    /**
     * What the eye sees that belongs to the world rather than to the place — how far the fog reaches, and
     * what colour the light itself arrives as. Read from `ClientLevel`'s own attribute system, which is why
     * this half cannot be settled by a server.
     *
     * Not how *much* light the sky gives: that is the sun's to say, and the nether's nought under a book's own sun would
     * leave it shining on nothing.
     *
     * Public because `BorrowedAirCheck` reads it: the list *is* the claim that these belong to the world,
     * and the check is what keeps the claim true against every biome in the game.
     */
    val SEEN: List<EnvironmentAttribute<*>> = listOf(
        EnvironmentAttributes.FOG_START_DISTANCE,
        EnvironmentAttributes.FOG_END_DISTANCE,
        EnvironmentAttributes.SKY_FOG_END_DISTANCE,
        EnvironmentAttributes.CLOUD_FOG_END_DISTANCE,
        EnvironmentAttributes.AMBIENT_LIGHT_COLOR,
        EnvironmentAttributes.SKY_LIGHT_COLOR,
        EnvironmentAttributes.DEFAULT_DRIPSTONE_PARTICLE,
    )

    /**
     * And what the world *does* to you, which the server settles alone — **its game rules, which come with the template
     * and with nothing else**: beds explode in `nether age` and not under `nether landmass`, `nether sky` or `nether air`
     * (Jonah).
     *
     * `SKY_LIGHT_LEVEL` is the nether's 4, a dim constant that is why it is never truly black in there, where an Age
     * with nothing overhead pins its own to zero. Only for an Age that is dark ([played]).
     */
    val PLAYED: List<EnvironmentAttribute<*>> = listOf(
        EnvironmentAttributes.SKY_LIGHT_LEVEL,
        EnvironmentAttributes.BED_RULE,
        EnvironmentAttributes.STRAW_BED_RULE,
        EnvironmentAttributes.RESPAWN_ANCHOR_WORKS,
        EnvironmentAttributes.SNOW_GOLEM_MELTS,
        EnvironmentAttributes.WATER_EVAPORATES,
        EnvironmentAttributes.FAST_LAVA,
        EnvironmentAttributes.PIGLINS_ZOMBIFY,
        EnvironmentAttributes.CAN_START_RAID,
    )

    /** [world]'s own look, laid on [layers] over what the type the level is [wearing] says — the client's half. */
    fun seen(layers: EnvironmentAttributeSystem.Builder, world: EnvironmentAttributeMap, wearing: EnvironmentAttributeMap) {
        for (attribute in SEEN) {
            if (!world.contains(attribute) && wearing.contains(attribute)) layDefault(layers, attribute) else lay(layers, attribute, world)
        }
    }

    /** And what standing in it is like — the server's. An Age with a day of its own keeps that day's light. */
    fun played(layers: EnvironmentAttributeSystem.Builder, world: EnvironmentAttributeMap, isLightless: Boolean) {
        val borrowed = if (isLightless) PLAYED else PLAYED - EnvironmentAttributes.SKY_LIGHT_LEVEL
        for (attribute in borrowed) lay(layers, attribute, world)
    }

    /**
     * One attribute as the game has it where no world says: `overworld air` in the nether, whose fog is drawn in by the
     * type the Age wears where the overworld says nothing of how far its own reaches.
     */
    private fun <Value : Any> layDefault(layers: EnvironmentAttributeSystem.Builder, attribute: EnvironmentAttribute<Value>) {
        layers.addConstantLayer(attribute) { _ -> attribute.defaultValue() }
    }

    /**
     * One attribute as [world] answers it, or nothing where that world says nothing about it.
     *
     * The entry's own modifier is what is laid rather than a value read out of it, so a world that
     * *adjusts* what is below rather than replacing it keeps doing so. It is vanilla's own
     * `addConstantLayer(map)` with the loop over `keySet` replaced by a loop over ours.
     */
    private fun <Value : Any> lay(
        layers: EnvironmentAttributeSystem.Builder,
        attribute: EnvironmentAttribute<Value>,
        world: EnvironmentAttributeMap,
    ) {
        val entry = world.get(attribute) ?: return
        layers.addConstantLayer(attribute) { below -> entry.applyModifier(below) }
    }
}
