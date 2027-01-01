package co.voik.agesandtheart.client

import co.voik.agesandtheart.age.aspect.Atmosphere
import co.voik.agesandtheart.age.aspect.Motes
import co.voik.ephemeris.Rgba
import co.voik.ephemeris.sky.CloudDeck
import co.voik.ephemeris.sky.LevelLooks
import co.voik.ephemeris.sky.Look
import co.voik.ephemeris.sky.SkyWander
import net.minecraft.world.attribute.EnvironmentAttributeLayer
import net.minecraft.world.attribute.WeatherAttributes
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.BlockPos
import net.minecraft.resources.Identifier
import co.voik.agesandtheart.age.aspect.BorrowedAir
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.dimension.DimensionType
import net.minecraft.world.attribute.AmbientParticle
import net.minecraft.world.attribute.EnvironmentAttribute
import net.minecraft.world.attribute.EnvironmentAttributeMap
import net.minecraft.world.attribute.EnvironmentAttributeSystem
import net.minecraft.world.attribute.EnvironmentAttributes
import org.joml.Vector3f
import org.joml.Vector3fc

/**
 * How an Age's air is painted, on the side that draws it.
 *
 * The server settles every attribute it can (`Atmosphere`), and these are the ones it cannot: a colour is
 * read from `ClientLevel`'s own attribute system, which is private, final, and built in its constructor.
 * So the look crosses on a payload and is laid on here as one more layer over vanilla's stack — which is
 * what an Age's air *is*, rather than a replacement for the world it stands in.
 *
 * **A colour nobody named is left alone.** Every field of a [Look] is null until a sentence sets it, and a
 * null lays no layer, so an Age that repaints its sky keeps whatever fog the biome under it had.
 */
object AgeAir {

    /** [layers] with this Age's own on top, or [layers] itself where this is not an Age of ours. */
    @JvmStatic
    fun paint(level: ClientLevel, layers: EnvironmentAttributeSystem.Builder): EnvironmentAttributeSystem.Builder {
        val told = LevelLooks.of(level.dimension()) ?: return layers
        val decks = told.sky.decks
        val world = told.airFrom?.let { worldNamed(level, it) }
        if (world == null && told.air.saysNothing && told.corners.isEmpty() && decks.isEmpty()) return layers
        // **First, so everything the book said sits over it.** This is the air of the world the Age has it
        // from, which the client resolves from a registry it already has — see [BorrowedAir].
        world?.let { BorrowedAir.seen(layers, it, wearing = level.dimensionType().attributes()) }
        val daylight = Daylight(level, fades = told.air.fadesAtNight != false)
        for (painted in painting(told.air)) painted.everywhere(layers, daylight)
        for ((biome, look) in told.corners) {
            for (painted in painting(look)) painted.onlyIn(layers, level, biome, daylight)
        }
        // Last, so it sits over the flat colour it darkens.
        deepened(told.air, decks)?.let { under -> under.onto(layers) }
        told.air.wander?.let { wander -> wandering(layers, level, wander) }
        return layers
    }

    /** The sky leant along its wander over whatever was painted under it, and the fog a share of the way. */
    private fun wandering(layers: EnvironmentAttributeSystem.Builder, level: ClientLevel, wander: SkyWander) {
        layers.addTimeBasedLayer(EnvironmentAttributes.SKY_COLOR) { was, _ ->
            wander.over(Rgba.of(was), level.gameTime).rgb()
        }
        layers.addTimeBasedLayer(EnvironmentAttributes.FOG_COLOR) { was, _ ->
            wander.over(Rgba.of(was), level.gameTime, FOG_SHARE_OF_THE_WANDER).rgb()
        }
    }

    /**
     * The attributes of the world named on this level's look, or null where the client has never heard of
     * it — which a renderer must survive rather than throw over.
     */
    private fun worldNamed(level: ClientLevel, world: ResourceKey<DimensionType>): EnvironmentAttributeMap? =
        level.registryAccess().lookup(Registries.DIMENSION_TYPE)
            .flatMap { it.get(world) }
            .map { it.value().attributes() }
            .orElse(null)

    /**
     * The air **under an overcast**, darkening with each deck you drop below.
     *
     * A sky with cloud between you and it should not be the colour of the sky: standing under the Spire's
     * two decks and seeing the same storm-grey you see above them makes the decks read as painted on rather
     * than as something you are beneath. So the air takes the deck's own tone as you pass it, and takes it
     * again — darker — under the next.
     *
     * **Keyed to the decks the Age actually has**, not written down beside them, so this is not the Spire's
     * special case: any sky given cloud layers gets the air that belongs under them, and moving a deck moves
     * its gloom with it.
     *
     * Null where there is nothing to be under.
     */
    private fun deepened(look: Look, decks: List<CloudDeck>): Deepening? {
        if (decks.isEmpty()) return null
        val open = look.sky ?: return null
        val openFog = look.fog ?: open
        // Outermost last, so the highest deck is the first thing you come down through.
        val falling = decks.sortedByDescending { it.height }
        return Deepening(open, openFog, falling)
    }

    /**
     * The sky and the fog as a function of how far below the decks the eye is.
     *
     * A positional layer rather than a constant one, which is the same mechanism a biome-confined colour
     * already uses — it is handed a position and asks what is true there.
     */
    private class Deepening(
        private val openSky: Rgba,
        private val openFog: Rgba,
        private val falling: List<CloudDeck>,
    ) {
        fun onto(layers: EnvironmentAttributeSystem.Builder) {
            layers.addPositionalLayer(EnvironmentAttributes.SKY_COLOR) { _, at, _ -> skyAt(at.y).rgb() }
            layers.addPositionalLayer(EnvironmentAttributes.FOG_COLOR) { _, at, _ -> fogAt(at.y).rgb() }
        }

        /** The open sky, then each deck's own gloom, each one dimmer than the last. */
        private fun skyAt(eyeY: Double): Rgba = toneAt(eyeY, openSky)

        private fun fogAt(eyeY: Double): Rgba = toneAt(eyeY, openFog)

        private fun toneAt(eyeY: Double, open: Rgba): Rgba {
            var tone = open
            var dimming = 1.0f
            for (deck in falling) {
                // Above it, and the ones below it cannot matter either — they are further down still.
                if (eyeY >= deck.height) break
                // The deck's own dark tone, dimmed once more for every deck already passed.
                dimming *= UNDER_EACH_DECK
                tone = deck.low.dimmed(dimming)
            }
            return tone
        }
    }

    /**
     * One attribute and what is asked of it, kept together so the pair stays typed — as `Atmosphere` does.
     * Mostly a value laid over whatever was there; [over] is handed that, for a value made from it.
     */
    private class Painted<Value : Any>(
        private val attribute: EnvironmentAttribute<Value>,
        private val over: (below: Value) -> Value,
    ) {
        constructor(attribute: EnvironmentAttribute<Value>, value: Value) : this(attribute, { _ -> value })

        fun everywhere(layers: EnvironmentAttributeSystem.Builder, daylight: Daylight) {
            layers.addTimeBasedLayer(attribute) { below, tick -> daylight.over(attribute, over(below), tick) }
        }

        fun onlyIn(layers: EnvironmentAttributeSystem.Builder, level: ClientLevel, biome: Identifier, daylight: Daylight) {
            layers.addPositionalLayer(attribute) { below, at, _ ->
                val here = level.getBiome(BlockPos.containing(at)).unwrapKey().orElse(null)?.identifier()
                if (here == biome) daylight.over(attribute, over(below), level.gameTime.toInt()) else below
            }
        }
    }

    /**
     * [tint]'s hue, as bright as [below] is.
     *
     * The lightmap starts every light level from the ambient colour, so it is the darkest anything is drawn.
     * The world's own is near black (`#0a0a0a` in the overworld), and a tint at full strength would light every
     * night and cave.
     */
    private fun hueAtBrightnessOf(tint: Rgba, below: Vector3fc): Vector3fc {
        val hue = tint.rgb()
        val tintBrightness = maxOf(hue.x(), hue.y(), hue.z())
        if (tintBrightness <= 0f) return hue
        val belowBrightness = maxOf(below.x(), below.y(), below.z())
        return Vector3f(hue).mul(belowBrightness / tintBrightness)
    }

    /**
     * What the day and the weather do to a value of ours, as they do to the world's own.
     *
     * Vanilla darkens its sky at night through the dimension's timelines and greys it in rain through
     * [WeatherAttributes], both layers under ours — so a colour laid over them took their place, and a
     * purple sky stayed purple at midnight (Jonah, walk 2026-10-06). Here the same tracks and the same rain
     * are applied to our value instead. An `unfading` sky skips the day's and keeps the weather's.
     */
    private class Daylight(private val level: ClientLevel, private val fades: Boolean) {
        private val clock = level.clockManager()
        private val weather = if (level.canHaveWeather()) WeatherAttributes.WeatherAccess.from(level) else null

        private val samplers = HashMap<EnvironmentAttribute<*>, List<EnvironmentAttributeLayer.TimeBased<*>>>()

        @Suppress("UNCHECKED_CAST")
        private fun <Value : Any> timelinesFor(attribute: EnvironmentAttribute<Value>): List<EnvironmentAttributeLayer.TimeBased<Value>> =
            samplers.getOrPut(attribute) {
                // Only the colours: the rest of what a look pins — the stars' brightness above all — is pinned
                // precisely to stand against the day's curve.
                if (!fades || attribute !in DARKENED_BY_THE_DAY) emptyList()
                else level.dimensionType().timelines()
                    .filter { attribute in it.value().attributes() }
                    .map { it.value().createTrackSampler(attribute, clock) }
            } as List<EnvironmentAttributeLayer.TimeBased<Value>>

        fun <Value : Any> over(attribute: EnvironmentAttribute<Value>, value: Value, tick: Int): Value {
            var result = timelinesFor(attribute).fold(value) { held, track -> track.applyTimeBased(held, tick) }
            val weather = weather ?: return result
            val thunder = weather.thunderLevel()
            val rain = weather.rainLevel() - thunder
            val lerp = attribute.type().stateChangeLerp()
            WeatherAttributes.RAIN.get(attribute)?.takeIf { rain > 0f }?.let { result = lerp.apply(rain, result, it.applyModifier(result)) }
            WeatherAttributes.THUNDER.get(attribute)?.takeIf { thunder > 0f }?.let { result = lerp.apply(thunder, result, it.applyModifier(result)) }
            return result
        }
    }

    /**
     * What one [Look] paints.
     *
     * [Look.haze] and [Look.ceiling] arrive as fractions of their own axis rather than distances, because a
     * writer says how thick the air is and only the client knows how far it can see.
     *
     * **One parameter where vanilla has several**, twice over: fog is a far edge with the near one a fixed share
     * of it, so thickening always draws the fog in rather than inverting somewhere in the middle; and the
     * light is the sky's and the ambient together, because a writer who says the light is green means all
     * of it — the ambient taking the colour at its own brightness. Both granular sets are still there for the
     * day a word wants one.
     */
    private fun painting(look: Look): List<Painted<*>> = buildList {
        look.sky?.let { add(Painted(EnvironmentAttributes.SKY_COLOR, it.rgb())) }
        look.cloud?.let { add(Painted(EnvironmentAttributes.CLOUD_COLOR, it.rgba())) }
        look.fog?.let { add(Painted(EnvironmentAttributes.FOG_COLOR, it.rgb())) }
        look.waterFog?.let { add(Painted(EnvironmentAttributes.WATER_FOG_COLOR, it.rgb())) }
        // One parameter for the light, because a writer who says the light is green means all of it.
        look.tint?.let { tint ->
            add(Painted(EnvironmentAttributes.SKY_LIGHT_COLOR, tint.rgb()))
            add(Painted(EnvironmentAttributes.AMBIENT_LIGHT_COLOR) { below -> hueAtBrightnessOf(tint, below) })
        }
        // How often is `Motes`', not ours: a lava spark has to be thinner than drifting ash to read as air.
        look.motes?.let { named ->
            Motes.ambient(named)?.let { add(Painted(EnvironmentAttributes.AMBIENT_PARTICLES, it)) }
        }
        look.haze?.let { haze ->
            val far = FURTHEST - haze * (FURTHEST - NEAREST)
            add(Painted(EnvironmentAttributes.FOG_END_DISTANCE, far))
            add(Painted(EnvironmentAttributes.FOG_START_DISTANCE, far * NEAR_SHARE_OF_FAR))
        }
        // Only the far edge: vanilla starts the water's fog at -8, which is behind the camera, and keeping
        // that is what makes a clear sea read as *further* rather than as a fade that begins later.
        look.murk?.let {
            add(Painted(EnvironmentAttributes.WATER_FOG_END_DISTANCE, CLEAREST - it * (CLEAREST - MURKIEST)))
        }
        look.starBrightness?.let { add(Painted(EnvironmentAttributes.STAR_BRIGHTNESS, it)) }
        look.ceiling?.let {
            val band = Atmosphere.HIGHEST_CLOUD - Atmosphere.LOWEST_CLOUD
            add(Painted(EnvironmentAttributes.CLOUD_HEIGHT, Atmosphere.LOWEST_CLOUD + it * band))
        }
    }

    /** The colours of a look, which the day darkens as it darkens the world's own. */
    private val DARKENED_BY_THE_DAY: Set<EnvironmentAttribute<*>> = setOf(
        EnvironmentAttributes.SKY_COLOR,
        EnvironmentAttributes.FOG_COLOR,
        EnvironmentAttributes.CLOUD_COLOR,
        EnvironmentAttributes.SKY_LIGHT_COLOR,
        EnvironmentAttributes.WATER_FOG_COLOR,
    )

    /** How far the fog's far edge stands at either end of the axis, in blocks. */
    private const val FURTHEST = 192f
    private const val NEAREST = 24f

    /** Where the fog begins, as a share of where it ends — vanilla's own ratio is about this. */
    private const val NEAR_SHARE_OF_FAR = 0.25f

    /**
     * How far you see underwater at either end of the axis, in blocks. Vanilla's own is 96, which sits
     * inside the band rather than at its middle — the whole point of the clear end is that it is further
     * than any sea you have swum in.
     */
    private const val CLEAREST = 256f
    private const val MURKIEST = 8f

    /**
     * How much dimmer the air gets under each further deck.
     *
     * One multiplication rather than a written-down colour per band: two decks then read as *deeper* rather
     * than as two unrelated greys, and a third deck needs nothing added.
     */
    private const val UNDER_EACH_DECK = 0.62f

    /** How far the fog follows a wandering sky — most of the way, or the horizon stays the colour it was. */
    private const val FOG_SHARE_OF_THE_WANDER = 0.7f
}
