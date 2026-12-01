package co.voik.agesandtheart.client

import co.voik.agesandtheart.age.cataclysm.MagnetosphereGlow
import co.voik.agesandtheart.age.cataclysm.SupernovaTimeline.COLLAPSE_SECONDS
import co.voik.agesandtheart.age.cataclysm.SupernovaTimeline.FRONT_ARRIVES_SECONDS
import co.voik.agesandtheart.age.cataclysm.SupernovaTimeline.FRONT_SETS_OUT_SECONDS
import co.voik.agesandtheart.age.cataclysm.SupernovaTimeline.RED_GIANT_SECONDS
import co.voik.agesandtheart.age.cataclysm.SupernovaTimeline.comeAt
import co.voik.agesandtheart.age.cataclysm.SupernovaTrial
import co.voik.agesandtheart.age.cataclysm.SupernovaTrialPayload
import co.voik.agesandtheart.location
import co.voik.ephemeris.Rgba
import co.voik.ephemeris.client.Blaze3dSkyCanvas
import co.voik.ephemeris.client.BodyLook
import co.voik.ephemeris.client.LevelRendering
import co.voik.ephemeris.client.SkyBlend
import co.voik.ephemeris.client.SkyCorner
import co.voik.ephemeris.client.SkyMoment
import co.voik.ephemeris.client.SkyPainter
import co.voik.ephemeris.client.SkyQuad
import co.voik.ephemeris.sky.Appearance
import co.voik.ephemeris.sky.Aurora
import co.voik.ephemeris.sky.CelestialBody
import co.voik.ephemeris.sky.LevelLooks
import co.voik.ephemeris.sky.SkySpec
import net.minecraft.client.DeltaTracker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.resources.Identifier
import net.minecraft.util.ARGB
import net.minecraft.world.attribute.EnvironmentAttributeSystem
import net.minecraft.world.attribute.EnvironmentAttributes
import org.joml.Quaternionf
import org.joml.Vector3f
import org.joml.Vector3fc
import org.joml.Vector4f
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A supernova's sky shown by hand (`/age supernova`) to try its looks (design §5.3 "The supernova").
 *
 * From the explosion the sun is gone, which Ephemeris is told ([LevelRendering.bodyLooks]), and the sky goes black;
 * a hard point flashes; then the front, a roiling sphere coloured as Outer Wilds' own is: a white core turning pale
 * cyan toward a ragged, churning edge, translucent sheets drifting outward through it, a streaked cyan halo round it.
 * It grows from the sun, so its disc's angular radius is `asin` of how far it has come: slow far off, racing at the
 * end, and torn the more the nearer it is.
 *
 * As it nears, every other body in the sky goes to silhouette inside a glowing outline of its square, brightest on
 * the side the front comes from: the supercharged particles meeting its magnetosphere. The contact whites out the
 * whole view, ground and all ([drawTheWhiteOut]).
 */
object SupernovaSky {

    val HUD_LAYER: Identifier = "supernova_white_out".location()

    private val trials = mutableMapOf<Identifier, SupernovaTrial>()

    fun register() {
        LevelRendering.skyOverlay(::draw)
        LevelRendering.bodyLooks(::looksFor)
        LevelRendering.environment(::paintTheAir)
    }

    /** The sun in a level showing a trial: swelling to a red giant, collapsing, and gone from the explosion on. */
    private fun looksFor(level: ClientLevel, spec: SkySpec): Map<Int, BodyLook> {
        val partialTick = Minecraft.getInstance().deltaTracker.getGameTimeDeltaPartialTick(false)
        val seconds = secondsIn(level, partialTick) ?: return emptyMap()
        val exploding = explodingSunOf(spec)
        val sun = sunLookAt(seconds)?.let { mapOf(exploding to it) } ?: emptyMap()
        val others = spec.bodies.withIndex()
            .filter { (index, _) -> index != exploding }
            .mapNotNull { (index, body) -> otherLookAt(index, body, seconds)?.let { index to it } }
        return sun + others
    }

    /**
     * Another body at [seconds]: a moon shrinking away as it is consumed and gone after; a sun swelling and brightening
     * as it is stripped, and gone from where it was once it is flung, drawn from there by [castOffOf].
     */
    private fun otherLookAt(index: Int, body: CelestialBody, seconds: Float): BodyLook? {
        if (seconds < 0f) return null
        if (body.phase != null) {
            val consuming = consumingAt(index, seconds)
            return when {
                consuming <= 0f -> null
                consuming >= 1f -> BodyLook.HIDDEN
                else -> BodyLook(sizeScale = 1f - smoothstep(0f, 1f, consuming))
            }
        }
        val (stripping, flinging) = castingOffAt(index, seconds)
        if (flinging > 0f) return BodyLook.HIDDEN
        if (stripping <= 0f) return null
        val own = (body.appearance as? Appearance.Sprite)?.tint ?: Rgba(1f, 1f, 1f)
        val swelling = smoothstep(0f, 1f, stripping)
        return BodyLook(sizeScale = lerp(1f, STRIPPED_SWELLS_TO, swelling), tint = own.lerp(STRIPPED_GLARE, swelling * STRIPPED_WHITENS))
    }

    // ---- When each other body meets the front --------------------------------------------------------------

    /** A share `0..1` that scatters [index] across its range, the same every time, so the bodies go in no order but always the same one. */
    private fun scattered(index: Int, salt: Int): Float {
        val mixed = (index * 374761393 + salt * 668265263).let { (it xor (it ushr 13)) * 1274126177 }
        return ((mixed xor (mixed ushr 16)) and 0xffff) / 65535f
    }

    /** The second at which the front has come [come] of the way. */
    private fun secondsWhenCome(come: Float): Float = FRONT_SETS_OUT_SECONDS + come * (FRONT_ARRIVES_SECONDS - FRONT_SETS_OUT_SECONDS)

    /** How far through being consumed body [index] is at [seconds], `0..1`, each at its own point in the front's approach. */
    private fun consumingAt(index: Int, seconds: Float): Float =
        ((seconds - consumedFromAt(index)) / CONSUMING_SECONDS).coerceIn(0f, 1f)

    /** The second body [index] begins to be consumed. */
    private fun consumedFromAt(index: Int): Float =
        secondsWhenCome(CONSUMED_FROM + (CONSUMED_BY - CONSUMED_FROM) * scattered(index, CONSUMING_SALT))

    /** How far through being stripped, and then through being flung, sun [index] is at [seconds], each `0..1`. */
    private fun castingOffAt(index: Int, seconds: Float): Pair<Float, Float> {
        val strippedFrom = secondsWhenCome(STRIPPED_FROM + STRIPPED_SPREAD * scattered(index, CASTING_OFF_SALT))
        val stripping = ((seconds - strippedFrom) / STRIPPING_SECONDS).coerceIn(0f, 1f)
        val flinging = ((seconds - strippedFrom - STRIPPING_SECONDS) / FLINGING_SECONDS).coerceIn(0f, 1f)
        return stripping to flinging
    }

    /**
     * The sun at [seconds] after the explosion, or null before its last three days:
     *
     * - **Swelling** over those days into a red giant, [GIANT] times its size and faster toward the end, its light
     *   going from its own through orange to a deep red.
     * - **Collapsing** over its last [COLLAPSE_SECONDS]: falling in hard, heating back through orange and yellow to
     *   white, unevenly but never anything but shrinking.
     * - **Gone** from the explosion on.
     */
    private fun sunLookAt(seconds: Float): BodyLook? {
        if (seconds >= 0f) return BodyLook.HIDDEN
        if (seconds < -RED_GIANT_SECONDS) return null
        val collapsing = ((seconds + COLLAPSE_SECONDS) / COLLAPSE_SECONDS).coerceIn(0f, 1f)
        if (collapsing <= 0f) {
            val swelling = ((seconds + RED_GIANT_SECONDS) / (RED_GIANT_SECONDS - COLLAPSE_SECONDS)).coerceIn(0f, 1f)
            val swollen = swelling * swelling
            return BodyLook(sizeScale = lerp(1f, GIANT, swollen), tint = colourAlong(SWELLING_COLOURS, swollen))
        }
        // Never anything but shrinking: the unevenness is how far along its fall it is, wobbled less than it moves on,
        // with a slight tremor over that.
        val uneven = COLLAPSE_UNEVENNESS * (2f * noiseRound(0f, 1, 0f, seconds * COLLAPSE_UNEVEN_PACE) - 1f)
        val along = (collapsing + uneven * collapsing * (1f - collapsing) * 4f).coerceIn(0f, 1f)
        val tremor = 1f + COLLAPSE_TREMOR * collapsing * (2f * noiseRound(0f, 1, 0f, seconds * COLLAPSE_TREMOR_PACE + 41f) - 1f)
        val size = lerp(GIANT, COLLAPSED, along * along) * tremor
        return BodyLook(sizeScale = size, tint = colourAlong(COLLAPSING_COLOURS, collapsing))
    }

    /** The colour [share] of the way along [stops], evenly spaced. */
    private fun colourAlong(stops: List<Rgba>, share: Float): Rgba {
        val along = share.coerceIn(0f, 1f) * (stops.size - 1)
        val from = along.toInt().coerceAtMost(stops.size - 2)
        return stops[from].lerp(stops[from + 1], along - from)
    }

    /** Which of [spec]'s bodies explodes: its first sun. */
    private fun explodingSunOf(spec: SkySpec): Int = spec.bodies.indexOfFirst { it.phase == null }.coerceAtLeast(0)

    fun remember(payload: SupernovaTrialPayload) {
        if (payload.isShown) trials[payload.level] = payload.trial else trials.remove(payload.level)
    }

    fun forget() = trials.clear()

    private fun secondsIn(level: ClientLevel, partialTick: Float): Float? {
        val trial = trials[level.dimension().identifier()] ?: return null
        return trial.secondsAt(level.gameTime + partialTick.toDouble())
    }

    private fun draw(moment: SkyMoment) {
        val trial = trials[moment.level.dimension().identifier()] ?: return
        val seconds = secondsIn(moment.level, moment.partOfATickOn) ?: return
        val sky = Sky.of(moment)
        if (seconds < 0f) {
            Blaze3dSkyCanvas.drawShapes(giantOf(sky.sun, seconds), SkyBlend.SHADE)
            return
        }
        val come = comeAt(seconds)
        val glowing = smoothstep(GLOW_BEGINS, GLOW_FULL, come)
        val castOff = sky.others.filter { it.isSun }
        // Once the white is total there is nothing left behind it but the suns the front cast off.
        val isWhitedOut = seconds >= whitedOutAt()
        for (body in castOff) drawCastOff(body, sky.sun.direction, glowing, seconds, isWhitedOut)
        if (isWhitedOut) return

        for (body in sky.others.filter { !it.isSun && it.isUp }) {
            val sinceConsumed = seconds - consumedFromAt(body.index)
            if (sinceConsumed > 0f) Blaze3dSkyCanvas.drawShapes(burstOf(body, sinceConsumed), SkyBlend.LIGHT)
            val consuming = (sinceConsumed / CONSUMING_SECONDS).coerceIn(0f, 1f)
            if (consuming >= 1f) continue
            val shrunk = 1f - smoothstep(0f, 1f, consuming)
            val flaring = 1f + CONSUMED_FLARE * sin(consuming * PI_F)
            Blaze3dSkyCanvas.drawShapes(silhouetteOf(body, glowing, shrunk), SkyBlend.SHADE)
            Blaze3dSkyCanvas.drawShapes(outlineOf(body, sky.sun.direction, glowing, shrunk, flaring), SkyBlend.LIGHT)
        }
        Blaze3dSkyCanvas.drawShapes(globulesOf(sky.sun.direction, seconds), SkyBlend.LIGHT)
        Blaze3dSkyCanvas.drawShapes(frontOf(sky.sun.direction, come, seconds), SkyBlend.LIGHT)
        Blaze3dSkyCanvas.drawShapes(shellsOf(sky.sun.direction, come, seconds), SkyBlend.LIGHT)
        Blaze3dSkyCanvas.drawShapes(streaksOf(sky.sun.direction, come, seconds), SkyBlend.LIGHT)
        val glow = trial.glow
        val drawsAll = glow == MagnetosphereGlow.ALL
        val auroraTicks = auroraClockAt(seconds, glowing)
        if (drawsAll || glow == MagnetosphereGlow.AURORA) {
            Blaze3dSkyCanvas.drawAurora(auroraOf(glowing), glowing, auroraTicks, agitation = glowing, streaksFrom = sky.sun.direction)
        }
        if (drawsAll || glow == MagnetosphereGlow.SHEATH) Blaze3dSkyCanvas.drawShapes(sheathOf(sky.sun.direction, glowing, seconds), SkyBlend.LIGHT)
        if (drawsAll || glow == MagnetosphereGlow.BOW_SHOCK) Blaze3dSkyCanvas.drawShapes(bowShockOf(sky.sun.direction, glowing, seconds), SkyBlend.LIGHT)
        Blaze3dSkyCanvas.drawShapes(flashOf(sky.sun, seconds), SkyBlend.LIGHT)
    }

    // ---- The sky, read as Ephemeris draws it -------------------------------------------------------------------

    /**
     * One body as it is drawn: which it is in the sky and whether a sun, its facing, how far off, the half-width of its
     * disc (a vanilla sun's is a quarter of its picture) and of its whole sprite, its first shape and its tint.
     */
    private class Placed(
        val index: Int,
        val isSun: Boolean,
        val facing: Quaternionf,
        val distance: Float,
        val discHalf: Float,
        val spriteHalf: Float,
        val shape: Identifier,
        val tint: Rgba,
    ) {
        val direction: Vector3f get() = facing.transform(Vector3f(UP))
        val isUp: Boolean get() = direction.y > BELOW_THE_HORIZON
    }

    /** The sun that explodes, the first in the level's sky, and every other body showing a sprite. */
    private class Sky(val sun: Placed, val others: List<Placed>) {
        companion object {
            fun of(moment: SkyMoment): Sky {
                val spec = LevelLooks.of(moment.level.dimension())?.sky ?: SkySpec.VANILLA
                val clock = moment.level.defaultClockTime
                fun placed(index: Int, body: CelestialBody): Placed? {
                    val sprite = body.appearance as? Appearance.Sprite ?: return null
                    val facing = SkyPainter.facingOf(body, clock, moment.sunAngle, moment.moonAngle)
                    val discHalf = sprite.angularSize * sprite.discShare
                    val isSun = body.phase == null
                    return Placed(index, isSun, facing, body.path.distanceAt(clock), discHalf, sprite.angularSize, sprite.shapes.first(), sprite.tint)
                }
                val exploding = explodingSunOf(spec)
                val sun = placed(exploding, spec.bodies[exploding]) ?: error("the level's first sun shows no sprite")
                val others = spec.bodies.withIndex().filter { (index, _) -> index != exploding }.mapNotNull { (index, body) -> placed(index, body) }
                return Sky(sun, others)
            }
        }
    }

    // ---- The red giant -----------------------------------------------------------------------------------------

    /**
     * The sun's face in its last three days, laid over the sun itself, whose light round it Ephemeris still draws
     * ([sunLookAt]): an opaque square rather than light, so a red giant is the deep red it is and not a pale one washed
     * into the blue behind it; mottled darker and brighter in cells that roil, inside the darker ring round its edge that
     * vanilla's sun has round its disc; and through its collapse the same square shrinking and heating to white.
     */
    private fun giantOf(sun: Placed, seconds: Float): List<SkyQuad> {
        val look = sunLookAt(seconds) ?: return emptyList()
        val colour = look.tint ?: return emptyList()
        val half = sun.discHalf * look.sizeScale
        val facing = sun.facing
        val heated = smoothstep(-COLLAPSE_SECONDS, 0f, seconds)
        fun cornerAt(u: Float, v: Float, band: Float): SkyCorner {
            val cells = valueNoise3(u * GIANT_CELL_SCALE, v * GIANT_CELL_SCALE, seconds * GIANT_ROIL) * 0.65f +
                valueNoise3(u * GIANT_CELL_SCALE * 2.3f, v * GIANT_CELL_SCALE * 2.3f, seconds * GIANT_ROIL * 1.7f + 17f) * 0.35f
            val mottled = GIANT_DARKEST + (GIANT_BRIGHTEST - GIANT_DARKEST) * cells
            val brightness = lerp(mottled, 1f, heated) * band
            return SkyCorner(pointOn(facing, sun.distance, u * half, v * half), colour.dimmed(brightness).limited().copy(alpha = 1f))
        }
        fun patch(fromU: Float, toU: Float, fromV: Float, toV: Float, band: Float): List<SkyQuad> {
            val acrossCells = maxOf(1, ((toU - fromU) * GIANT_CELLS / 2f).roundToInt())
            val downCells = maxOf(1, ((toV - fromV) * GIANT_CELLS / 2f).roundToInt())
            val corners = List(acrossCells + 1) { across ->
                List(downCells + 1) { down ->
                    cornerAt(lerp(fromU, toU, across.toFloat() / acrossCells), lerp(fromV, toV, down.toFloat() / downCells), band)
                }
            }
            return (0..<acrossCells).flatMap { across ->
                (0..<downCells).map { down ->
                    SkyQuad(corners[across][down], corners[across + 1][down], corners[across + 1][down + 1], corners[across][down + 1])
                }
            }
        }
        fun ring(inner: Float, outer: Float, band: Float): List<SkyQuad> =
            patch(-outer, outer, inner, outer, band) + patch(-outer, outer, -outer, -inner, band) +
                patch(-outer, -inner, -inner, inner, band) + patch(inner, outer, -inner, inner, band)
        val middle = patch(-GIANT_RING, GIANT_RING, -GIANT_RING, GIANT_RING, 1f)
        return middle + ring(GIANT_RING, 1f, GIANT_RING_BRIGHTNESS)
    }

    /** Smooth noise `0..1` through space and time, for the giant's roiling cells. */
    private fun valueNoise3(x: Float, y: Float, z: Float): Float {
        fun hashed(ix: Int, iy: Int, iz: Int): Float {
            val mixed = (ix * 374761393 + iy * 668265263 + iz * 1274126177).let { (it xor (it ushr 13)) * 1103515245 }
            return ((mixed xor (mixed ushr 16)) and 0xffff) / 65535f
        }
        fun eased(t: Float) = t * t * (3f - 2f * t)
        val ix = floor(x).toInt()
        val iy = floor(y).toInt()
        val iz = floor(z).toInt()
        val fx = eased(x - ix)
        val fy = eased(y - iy)
        val fz = eased(z - iz)
        fun plane(z: Int): Float {
            val near = lerp(hashed(ix, iy, z), hashed(ix + 1, iy, z), fx)
            val far = lerp(hashed(ix, iy + 1, z), hashed(ix + 1, iy + 1, z), fx)
            return lerp(near, far, fy)
        }
        return lerp(plane(iz), plane(iz + 1), fz)
    }

    // ---- The air -----------------------------------------------------------------------------------------------

    /**
     * How far the day has gone from the sky at [seconds]: dimming a little as the giant swells, falling to night through
     * its collapse, and night from the explosion on, stars and all.
     */
    private fun nightAt(seconds: Float): Float = when {
        seconds < -RED_GIANT_SECONDS -> 0f
        seconds < -COLLAPSE_SECONDS -> GIANT_DIMS * sq(((seconds + RED_GIANT_SECONDS) / (RED_GIANT_SECONDS - COLLAPSE_SECONDS)).coerceIn(0f, 1f))
        seconds < 0f -> lerp(GIANT_DIMS, 1f, smoothstep(-COLLAPSE_SECONDS, 0f, seconds))
        else -> 1f
    }

    /** How red the giant's light has turned the day at [seconds], gone again as it collapses. */
    private fun reddenedAt(seconds: Float): Float = when {
        seconds < -RED_GIANT_SECONDS || seconds >= 0f -> 0f
        seconds < -COLLAPSE_SECONDS -> sq(((seconds + RED_GIANT_SECONDS) / (RED_GIANT_SECONDS - COLLAPSE_SECONDS)).coerceIn(0f, 1f))
        else -> 1f - smoothstep(-COLLAPSE_SECONDS, 0f, seconds)
    }

    /**
     * The air of a level showing a trial, as an eclipse's is painted: the sky, the fog, the light on the ground and the
     * clouds going to night by [nightAt], the light reddening with the giant, and the stars coming out.
     */
    private fun paintTheAir(level: ClientLevel, layers: EnvironmentAttributeSystem.Builder): EnvironmentAttributeSystem.Builder {
        val name = level.dimension().identifier()
        fun secondsNow(): Float? =
            trials[name]?.secondsAt(level.gameTime + Minecraft.getInstance().deltaTracker.getGameTimeDeltaPartialTick(false).toDouble())
        fun night() = secondsNow()?.let(::nightAt) ?: 0f
        fun reddened() = secondsNow()?.let(::reddenedAt) ?: 0f
        fun toward(was: Vector3fc, to: Rgba, how: Float): Vector3fc = if (how <= 0f) was else Rgba.of(was).lerp(to, how).rgb()
        layers.addTimeBasedLayer(EnvironmentAttributes.SKY_LIGHT_FACTOR) { was, _ -> lerp(was, NIGHT_SKY_LIGHT_FACTOR, night()) }
        layers.addTimeBasedLayer(EnvironmentAttributes.SKY_COLOR) { was, _ -> toward(was, NIGHT_SKY, night()) }
        layers.addTimeBasedLayer(EnvironmentAttributes.FOG_COLOR) { was, _ -> toward(was, NIGHT_FOG, night()) }
        layers.addTimeBasedLayer(EnvironmentAttributes.SKY_LIGHT_COLOR) { was, _ ->
            toward(toward(was, GIANT_LIGHT, reddened() * GIANT_REDDENS), NIGHT_LIGHT, night())
        }
        layers.addTimeBasedLayer(EnvironmentAttributes.STAR_BRIGHTNESS) { was, _ -> maxOf(was, NIGHT_STARS * night()) }
        layers.addTimeBasedLayer(EnvironmentAttributes.CLOUD_COLOR) { was, _ ->
            val how = night()
            if (how <= 0f) was else Vector4f(lerp(was.x(), NIGHT_CLOUDS.red, how), lerp(was.y(), NIGHT_CLOUDS.green, how), lerp(was.z(), NIGHT_CLOUDS.blue, how), was.w())
        }
        layers.addTimeBasedLayer(EnvironmentAttributes.SUNRISE_SUNSET_COLOR) { was, _ ->
            val how = night()
            if (how <= 0f) was else Vector4f(was.x(), was.y(), was.z(), was.w() * (1f - how))
        }
        return layers
    }

    // ---- The front ---------------------------------------------------------------------------------------------

    /**
     * The front [come] of the way here, about [sun]: a sphere seen whole, blinding white through its middle and turning
     * pale cyan toward the edge, where alone it roils; the roil a relief of broad swells over the whole outer band,
     * rising and falling and turning, its ridges burning brightest, so it shifts as a heightfield would; its edge the
     * same relief standing out, never round; and past the edge a cyan halo, streaked, flaring over the swells. It heaves
     * the harder the nearer it is.
     *
     * The mesh follows the edge: each ring lies at a share of the edge's own reach, so the edge is drawn by the geometry
     * and stays crisp however it heaves.
     */
    private fun frontOf(sun: Vector3f, come: Float, seconds: Float): List<SkyQuad> {
        if (come <= 0f || come >= 1f) return emptyList()
        val radius = asin(come)
        val nearing = smoothstep(0.3f, 1f, come)
        val heave = HEAVE_FAR + (HEAVE_NEAR - HEAVE_FAR) * nearing
        val reliefAtTheEdge = FloatArray(FRONT_SEGMENTS + 1) { segment -> reliefOf(phiOf(segment, FRONT_SEGMENTS), 0f, seconds) }
        val edges = FloatArray(FRONT_SEGMENTS + 1) { segment -> radius * (1f + heave * (2f * reliefAtTheEdge[segment] - 1f)) }
        return discAround(sun, edges, FRONT_RINGS_AT) { across, phi, segment ->
            val atTheEdge = reliefAtTheEdge[segment]
            val flaring = 1f + SWELL_FLARE * (2f * atTheEdge - 1f).coerceAtLeast(0f)
            val inside = 1f - smoothstep(1f - EDGE_SOFTNESS, 1f, across)
            val outer = smoothstep(CORE_ENDS, 1f, across)
            val relief = reliefOf(phi, (1f - across) * RELIEF_DEPTH, seconds)
            val ridge = 1f - abs(2f * relief - 1f)
            val roiling = OUTER_BRIGHTNESS * (RELIEF_FLOOR + (1f - RELIEF_FLOOR) * relief) + EDGE_BRIGHTNESS * ridge * ridge * flaring
            val face = FRONT_FACE.lerp(FRONT_RIM, outer).dimmed(inside * (CORE_BRIGHTNESS * (1f - outer) + roiling * outer))
            val beyond = if (across > 1f) exp(-(across - 1f) / (HALO_SHARE * flaring)) else 1f
            val streaks = STREAKS_FLOOR + (1f - STREAKS_FLOOR) * noiseRound(phi, STREAK_LOBES, 0f, seconds * STREAK_FLICKER)
            val glow = FRONT_HALO.dimmed(HALO_BRIGHTNESS * beyond * streaks * flaring * (1f - inside * HALO_UNDER_THE_FACE))
            face.plus(glow).limited()
        }
    }

    /**
     * The front's relief at [phi] round it and [depth] in from its edge, `0..1`: broad swells over the whole of it, finer
     * ones riding on them, each rising and falling in place and slowly turning, so the whole surface shifts. [apart]
     * gives a shell a relief of its own.
     */
    private fun reliefOf(phi: Float, depth: Float, seconds: Float, apart: Float = 0f): Float =
        fbmRound(phi, RELIEF_LOBES, seconds * RELIEF_TURN + apart, depth + seconds * RELIEF_HEAVE + apart)


    // ---- The globules ------------------------------------------------------------------------------------------

    /**
     * One speck of plasma thrown out: which way round, how far out through its cloud (`0` its inner edge, `1` its outer),
     * how fast against the rest, how big, how drawn out along its path, how bright, and what lumps its outline.
     */
    private class Speck(
        val bearing: Float,
        val outThrough: Float,
        val pace: Float,
        val size: Float,
        val stretch: Float,
        val brightness: Float,
        /** How far its outline reaches at each of [SPECK_SEGMENTS] round it, a share of its size: lumped, never round. */
        val outline: FloatArray,
        /** How long it lasts against the rest of its cloud. */
        val lastsFor: Float,
    )

    /**
     * A cloud of [count] specks, clumped as thrown plasma is: most gathered round [clumps] knots scattered through the
     * cloud, the rest anywhere in it.
     */
    private fun cloudOf(count: Int, clumps: Int, seed: Long, paceSpread: Float): List<Speck> {
        val random = java.util.Random(seed)
        fun between(from: Float, to: Float) = from + (to - from) * random.nextFloat()
        val knots = List(clumps) { between(0f, 2f * PI_F) to random.nextFloat() }
        return List(count) {
            val isClumped = random.nextFloat() < CLUMPED_SHARE
            val (bearing, outThrough) = if (isClumped) {
                val (knotBearing, knotOut) = knots[random.nextInt(knots.size)]
                (knotBearing + random.nextGaussian().toFloat() * CLUMP_SPREAD_ROUND) to
                    (knotOut + random.nextGaussian().toFloat() * CLUMP_SPREAD_OUT).coerceIn(0f, 1f)
            } else {
                between(0f, 2f * PI_F) to random.nextFloat()
            }
            Speck(
                bearing = bearing,
                outThrough = outThrough,
                pace = 1f + (random.nextFloat() * 2f - 1f) * paceSpread,
                size = between(SMALLEST_SPECK, LARGEST_SPECK),
                stretch = between(LEAST_STRETCH, MOST_STRETCH),
                brightness = between(DIMMEST_SPECK, 1f),
                outline = outlineOf(random.nextFloat() * 100f),
                lastsFor = SHORTEST_LIVED + (1f - SHORTEST_LIVED) * sqrt(random.nextFloat()),
            )
        }
    }

    /** A speck's lumped outline, from [lumps], which picks its shape. */
    private fun outlineOf(lumps: Float): FloatArray = FloatArray(SPECK_SEGMENTS + 1) { segment ->
        1f + SPECK_LUMPINESS * (2f * noiseRound(phiOf(segment, SPECK_SEGMENTS), SPECK_LUMPS, 0f, lumps) - 1f)
    }

    private val FAST_CLOUD: List<Speck> by lazy { cloudOf(FAST_SPECKS, FAST_CLUMPS, FAST_SEED, FAST_PACE_SPREAD) }
    private val SLOW_CLOUD: List<Speck> by lazy { cloudOf(SLOW_SPECKS, SLOW_CLUMPS, SLOW_SEED, SLOW_PACE_SPREAD) }

    /**
     * The plasma thrown out before the front sets out: a sparse cloud flung far and fast and soon gone, and a dense one
     * travelling at about the front's own rate but well ahead of it, a gap between. Each cloud is deep, specks from near
     * its inner edge to far past it, and each speck flies straight out at its own steady speed and fades in its own time.
     */
    private fun globulesOf(sun: Vector3f, seconds: Float): List<SkyQuad> {
        val around = basisAround(sun)
        val fast = FAST_CLOUD.flatMap { speck ->
            val showing = showingOf(speck, seconds, FAST_GONE_BY)
            if (showing <= 0f) return@flatMap emptyList()
            val cloud = asin((seconds * FAST_RATE * speck.pace).coerceIn(0f, NEAREST_GLOBULE))
            val out = cloud * (FAST_INNER + FAST_DEPTH * speck.outThrough)
            speckAt(around, out, speck, showing)
        }
        val slow = SLOW_CLOUD.flatMap { speck ->
            val showing = showingOf(speck, seconds, SLOW_GONE_BY)
            if (showing <= 0f) return@flatMap emptyList()
            val cloud = asin((seconds / FRONT_ARRIVES_SECONDS * SLOW_PACE * speck.pace).coerceIn(0f, NEAREST_GLOBULE))
            val out = cloud * (SLOW_INNER + SLOW_DEPTH * speck.outThrough)
            speckAt(around, out, speck, showing)
        }
        return fast + slow
    }

    /**
     * How much of [speck] shows at [seconds]: gone at its own time within its cloud's [goneBy], most of them toward the
     * end of it, fading over the last of its own life, so a cloud holds dense and then thins out quickly, speck by
     * speck, as Outer Wilds' does.
     */
    private fun showingOf(speck: Speck, seconds: Float, goneBy: Float): Float {
        val gone = goneBy * speck.lastsFor
        return 1f - smoothstep(gone * (1f - SPECK_FADES_OVER), gone, seconds)
    }

    /**
     * A speck [out] from [sun] toward [bearing]: a hard-edged blob drawn out along its path, its outline lumped, its heart
     * blinding white however bright the speck, its rim cyan and as bright as the speck is, with a thin feather of light
     * round it.
     */
    private fun speckAt(around: Triple<Vector3f, Vector3f, Vector3f>, out: Float, speck: Speck, showing: Float): List<SkyQuad> {
        if (out <= 0f) return emptyList()
        val (pole, across, along) = around
        val roundOut = Vector3f(across).mul(cos(speck.bearing)).add(Vector3f(along).mul(sin(speck.bearing)))
        val at = Vector3f(pole).mul(cos(out)).add(Vector3f(roundOut).mul(sin(out)))
        val outward = Vector3f(pole).mul(-sin(out)).add(Vector3f(roundOut).mul(cos(out)))
        val sideways = Vector3f(along).mul(cos(speck.bearing)).sub(Vector3f(across).mul(sin(speck.bearing)))
        val size = speck.size * (1f + out * SPECK_GROWTH)
        val lengthwise = size * speck.stretch
        fun pointAt(segment: Int, share: Float): Vector3f {
            val round = phiOf(segment, SPECK_SEGMENTS)
            val reach = share * speck.outline[segment]
            return Vector3f(at).add(Vector3f(outward).mul(cos(round) * lengthwise * reach)).add(Vector3f(sideways).mul(sin(round) * size * reach))
        }
        val heart = BLINDING.dimmed(showing)
        val rim = FRONT_RIM.dimmed(showing * speck.brightness * (1f - SPECK_RIM_DIMS))
        val bands = listOf(0f to heart, SPECK_BODY to heart, 1f to rim, 1f + SPECK_FEATHER to NOTHING)
        return (0..<SPECK_SEGMENTS).flatMap { segment ->
            bands.zipWithNext().map { (inner, outer) ->
                SkyQuad(
                    SkyCorner(pointAt(segment, inner.first), inner.second),
                    SkyCorner(pointAt(segment + 1, inner.first), inner.second),
                    SkyCorner(pointAt(segment + 1, outer.first), outer.second),
                    SkyCorner(pointAt(segment, outer.first), outer.second),
                )
            }
        }
    }

    // ---- The shells --------------------------------------------------------------------------------------------

    /**
     * The shells running just ahead of the front, mostly clear: each its own faint sphere with its own heaving relief,
     * an erratic way ahead, flickering, so the sky fills with them before the front itself arrives. Their edges are
     * rings of the mesh, so stay crisp.
     */
    private fun shellsOf(sun: Vector3f, come: Float, seconds: Float): List<SkyQuad> {
        val underway = smoothstep(SHELLS_APPEAR_FROM, SHELLS_APPEAR_BY, come)
        if (underway <= 0f) return emptyList()
        return SHELL_LEADS.indices.flatMap { index ->
            val apart = (index + 1) * SHELLS_APART
            val hasPassed = seconds >= SHELLS_PASS_AT[index]
            if (hasPassed) return@flatMap emptyList()
            val radius = asin(shellComeAt(index, seconds).coerceAtMost(NEAREST_SHELL))
            val flicker = 1f - SHELL_FLICKER * noiseRound(0f, 1, 0f, seconds * SHELL_FLICKER_PACE + apart * 3f)
            val edges = FloatArray(SHELL_SEGMENTS + 1) { segment ->
                radius * (1f + HEAVE_NEAR * (2f * reliefOf(phiOf(segment, SHELL_SEGMENTS), 0f, seconds, apart) - 1f))
            }
            discAround(sun, edges, SHELL_RINGS_AT) { across, _, _ ->
                val edge = exp(-sq((across - 1f) / SHELL_EDGE_SHARE))
                val fill = if (across < 1f) SHELL_FILL else 0f
                FRONT_RIM.dimmed(underway * flicker * (edge * SHELL_EDGE_BRIGHTNESS + fill)).limited()
            }
        }
    }

    /** How far shell [index] has come at [seconds], `0..1` and past: an erratic way ahead of the front. */
    private fun shellComeAt(index: Int, seconds: Float): Float {
        val apart = (index + 1) * SHELLS_APART
        val erratic = SHELL_STEADINESS + (1f - SHELL_STEADINESS) * 2f * noiseRound(0f, 1, 0f, seconds * SHELL_LURCH + apart)
        return comeAt(seconds) + SHELL_LEADS[index] * erratic
    }

    /** When each shell first reaches the eye and passes through it, in seconds after the explosion; it is never drawn again. */
    private val SHELLS_PASS_AT: List<Float> by lazy {
        SHELL_LEADS.indices.map { index ->
            generateSequence(FRONT_SETS_OUT_SECONDS) { it + SHELL_PASSING_STEP }
                .takeWhile { it < FRONT_ARRIVES_SECONDS }
                .firstOrNull { shellComeAt(index, it) >= 1f } ?: FRONT_ARRIVES_SECONDS
        }
    }

    // ---- The streaks -------------------------------------------------------------------------------------------

    /** One streak of light rushing out from the sun's bearing: which way round, where it starts, how fast, how long. */
    private class Streak(val bearing: Float, val startsAt: Float, val pace: Float, val length: Float, val width: Float, val brightness: Float)

    private val STREAKS: List<Streak> by lazy {
        val random = java.util.Random(STREAK_SEED)
        fun between(from: Float, to: Float) = from + (to - from) * random.nextFloat()
        List(STREAK_COUNT) {
            Streak(
                bearing = between(0f, 2f * PI_F),
                startsAt = between(0f, PI_F + MOST_STREAK_LENGTH),
                pace = between(SLOWEST_STREAK, FASTEST_STREAK),
                length = between(SHORTEST_STREAK_LENGTH, MOST_STREAK_LENGTH),
                width = between(NARROWEST_STREAK, WIDEST_STREAK),
                brightness = between(DIMMEST_STREAK, 1f),
            )
        }
    }

    /**
     * Cyan lines rushing out from the sun's bearing across the whole sky and down past the horizon, as if the eye were
     * flying into the front: each a ray along a great circle from the sun, bright at its head and fading down its tail,
     * coming faster and longer the nearer the front is.
     */
    private fun streaksOf(sun: Vector3f, come: Float, seconds: Float): List<SkyQuad> {
        val showing = smoothstep(STREAKS_BEGIN, STREAKS_FULL, come)
        if (showing <= 0f) return emptyList()
        val rush = 1f + STREAK_RUSH * smoothstep(STREAKS_BEGIN, 1f, come)
        val (_, across, along) = basisAround(sun)
        return STREAKS.flatMap { streak ->
            val length = streak.length * rush
            val travel = PI_F + length
            val head = (streak.startsAt + seconds * streak.pace * rush).mod(travel)
            val tail = head - length
            val sideways = Vector3f(along).mul(cos(streak.bearing)).sub(Vector3f(across).mul(sin(streak.bearing)))
            listOf(streak.width * STREAK_HALO_WIDENS to STREAK_HALO_KEEPS, streak.width to 1f).flatMap { (width, keeps) ->
                val points = (0..STREAK_POINTS).map { step ->
                    val share = step.toFloat() / STREAK_POINTS
                    val theta = (tail + share * length).coerceIn(0f, PI_F)
                    val halfWidth = width * (STREAK_NEAR_THE_SUN + sin(theta))
                    val middle = directionAround(sun, theta, streak.bearing)
                    val brightness = showing * streak.brightness * keeps * share * share
                    Triple(middle, Vector3f(sideways).mul(halfWidth), STREAK.dimmed(brightness).limited())
                }
                points.zipWithNext().map { (from, to) ->
                    SkyQuad(
                        SkyCorner(Vector3f(from.first).sub(from.second), from.third),
                        SkyCorner(Vector3f(to.first).sub(to.second), to.third),
                        SkyCorner(Vector3f(to.first).add(to.second), to.third),
                        SkyCorner(Vector3f(from.first).add(from.second), from.third),
                    )
                }
            }
        }
    }

    /** A hard round point where the sun was, white at its heart and cyan round it, shrinking away as the front sets out. */
    private fun flashOf(sun: Placed, seconds: Float): List<SkyQuad> {
        if (seconds >= FLASH_SECONDS) return emptyList()
        val fading = 1f - seconds / FLASH_SECONDS
        val reach = atan(sun.discHalf / sun.distance) * FLASH_REACH * fading
        val edges = FloatArray(FLASH_SEGMENTS + 1) { reach }
        return discAround(sun.direction, edges, FLASH_RINGS_AT) { across, _, _ ->
            val heart = 1f - smoothstep(0f, FLASH_HEART, across)
            val round = 1f - smoothstep(FLASH_HEART, 1f, across)
            FLASH.lerp(FRONT_FACE, heart).dimmed(fading * (FLASH_ROUND * round + heart)).limited()
        }
    }

    // ---- The other bodies ------------------------------------------------------------------------------------

    /** The body's disc gone dark against the front's light, [shrunk] to that share of itself as it is consumed. */
    private fun silhouetteOf(body: Placed, glowing: Float, shrunk: Float = 1f): List<SkyQuad> =
        squareAround(body.facing, body.distance, body.discHalf * shrunk, THE_DARK.copy(alpha = glowing * SILHOUETTE))

    /**
     * A glowing outline of the body's square, bright where it hugs the disc and fading outward, and brightest on the
     * side facing [sun], where the front comes from.
     */
    private fun outlineOf(body: Placed, sun: Vector3f, glowing: Float, shrunk: Float = 1f, flaring: Float = 1f): List<SkyQuad> {
        if (glowing <= 0f) return emptyList()
        val half = body.discHalf * shrunk
        val whitened = ((flaring - 1f) / CONSUMED_FLARE).coerceIn(0f, 1f)
        val colour = OUTLINE.lerp(BLINDING, whitened)
        val towardTheSun = Vector3f(sun).sub(body.direction)
        fun facingTheFront(direction: Vector3f): Float {
            val out = Vector3f(direction).sub(body.direction)
            val isDegenerate = out.lengthSquared() == 0f || towardTheSun.lengthSquared() == 0f
            val alignment = if (isDegenerate) 0f else out.normalize().dot(Vector3f(towardTheSun).normalize())
            return LEE_SIDE + (1f - LEE_SIDE) * (0.5f + 0.5f * alignment)
        }
        fun ring(width: Float, brightness: Float): List<SkyQuad> =
            squareRing(body.facing, body.distance, half, half * (1f + width)) { direction, isInner ->
                if (isInner) colour.dimmed(glowing * brightness * flaring * facingTheFront(direction)).limited() else NOTHING
            }
        return ring(OUTLINE_TIGHT, OUTLINE_TIGHT_BRIGHTNESS) + ring(OUTLINE_SOFT, OUTLINE_SOFT_BRIGHTNESS)
    }

    // ---- Bodies met by the front ---------------------------------------------------------------------------

    private val BURST: List<Speck> by lazy { cloudOf(BURST_SPECKS, BURST_CLUMPS, BURST_SEED, BURST_PACE_SPREAD) }

    /** The plasma a consumed body throws off, [since] seconds after it began to go: specks flung out all round it, thinning. */
    private fun burstOf(body: Placed, since: Float): List<SkyQuad> {
        if (since >= BURST_SECONDS * LONGEST_BURST) return emptyList()
        val around = basisAround(body.direction)
        val rim = atan(body.discHalf / body.distance)
        return BURST.flatMap { speck ->
            val showing = showingOf(speck, since, BURST_SECONDS)
            if (showing <= 0f) return@flatMap emptyList()
            val out = rim + BURST_REACH * speck.pace * (since / BURST_SECONDS) * (BURST_INNER + speck.outThrough)
            speckAt(around, out, speck, showing)
        }
    }

    /**
     * A sun the front casts off: its outline glowing as the others do; then stripped, a sheath of its plasma streaming
     * away from the exploding sun as it swells and brightens ([otherLookAt]); then flung along the line away from the
     * exploding sun, shrinking to a star's size as it goes, its sheath trailing; and left there as a bright star, through
     * the white-out and after.
     */
    private fun drawCastOff(body: Placed, sun: Vector3f, glowing: Float, seconds: Float, isWhitedOut: Boolean) {
        val (stripping, flinging) = castingOffAt(body.index, seconds)
        val flung = flungTo(body.direction, sun, FLUNG_DEGREES * DEGREES * easedOut(flinging))
        if (flinging >= 1f) {
            if (flung.y > BELOW_THE_HORIZON) Blaze3dSkyCanvas.drawGlow(facingToward(body, flung), body.distance, STAR_SIZE, LINGERING_STAR)
            return
        }
        if (isWhitedOut || !body.isUp) return
        if (flinging <= 0f) {
            Blaze3dSkyCanvas.drawShapes(outlineOf(body, sun, glowing), SkyBlend.LIGHT)
            if (stripping > 0f) Blaze3dSkyCanvas.drawShapes(sheathOff(body.direction, body.discHalf * lerp(1f, STRIPPED_SWELLS_TO, stripping), body.distance, sun, stripping, seconds), SkyBlend.LIGHT)
            return
        }
        val shrinking = easedOut(flinging)
        val half = lerp(body.spriteHalf * STRIPPED_SWELLS_TO, STAR_SIZE / body.discHalf * body.spriteHalf, shrinking)
        Blaze3dSkyCanvas.drawBody(
            shape = body.shape,
            orientation = facingToward(body, flung),
            distance = body.distance,
            angularSize = half,
            tint = body.tint.lerp(STRIPPED_GLARE, STRIPPED_WHITENS),
            veil = Rgba.CLEAR,
            emitsOwnLight = true,
            palette = null,
            glowStrength = 1f,
        )
        val trailing = 1f - flinging
        Blaze3dSkyCanvas.drawShapes(sheathOff(flung, half * body.discHalf / body.spriteHalf, body.distance, sun, trailing, seconds), SkyBlend.LIGHT)
    }

    /** Where [body] has been flung to, [angle] radians on from where it was along the great circle away from [sun]. */
    private fun flungTo(body: Vector3f, sun: Vector3f, angle: Float): Vector3f {
        if (angle <= 0f) return Vector3f(body)
        val axis = Vector3f(sun).cross(body)
        if (axis.lengthSquared() < 1e-8f) axis.set(basisAround(body).second)
        return Quaternionf().rotationAxis(angle, axis.normalize()).transform(Vector3f(body))
    }

    /** [body]'s own facing carried round to stand at [to], so its square keeps the roll it had. */
    private fun facingToward(body: Placed, to: Vector3f): Quaternionf =
        Quaternionf().rotationTo(body.direction, to).mul(body.facing)

    /**
     * A sun's sheath streaming off it away from [sun]: ribbons of plasma from its rim at [at], [discHalf] across its
     * disc, most of them on the side away from the exploding sun, as long and as bright as [strength] has them.
     */
    private fun sheathOff(at: Vector3f, discHalf: Float, distance: Float, sun: Vector3f, strength: Float, seconds: Float): List<SkyQuad> {
        if (strength <= 0f) return emptyList()
        val (_, across, along) = basisAround(at)
        val awayFromTheSun = Vector3f(at).mul(at.dot(sun)).sub(sun)
        val awayBearing = if (awayFromTheSun.lengthSquared() < 1e-8f) 0f else atan2(awayFromTheSun.dot(along), awayFromTheSun.dot(across))
        val rim = atan(discHalf / distance)
        return SHEATH_RIBBONS.flatMap { ribbon ->
            val bearing = awayBearing + ribbon.spread
            val length = rim * SHEATH_LENGTH * ribbon.length * strength
            val flicker = 1f - SHEATH_FLICKER * noiseRound(0f, 1, 0f, seconds * SHEATH_FLICKER_PACE + ribbon.phase)
            val sideways = Vector3f(along).mul(cos(bearing)).sub(Vector3f(across).mul(sin(bearing)))
            val points = (0..SHEATH_POINTS).map { step ->
                val share = step.toFloat() / SHEATH_POINTS
                val middle = directionAround(at, rim + share * length, bearing)
                val brightness = strength * ribbon.brightness * flicker * (1f - share) * (1f - share)
                Triple(middle, Vector3f(sideways).mul(SHEATH_WIDTH * (1f - share * 0.6f)), FRONT_RIM.lerp(BLINDING, 1f - share).dimmed(brightness).limited())
            }
            points.zipWithNext().map { (from, to) ->
                SkyQuad(
                    SkyCorner(Vector3f(from.first).sub(from.second), from.third),
                    SkyCorner(Vector3f(to.first).sub(to.second), to.third),
                    SkyCorner(Vector3f(to.first).add(to.second), to.third),
                    SkyCorner(Vector3f(from.first).add(from.second), from.third),
                )
            }
        }
    }

    /** One ribbon of a stripped sun's sheath: how far round from straight away from the sun, how long, how bright, its flicker. */
    private class SheathRibbon(val spread: Float, val length: Float, val brightness: Float, val phase: Float)

    private val SHEATH_RIBBONS: List<SheathRibbon> by lazy {
        val random = java.util.Random(SHEATH_SEED)
        List(SHEATH_RIBBON_COUNT) {
            val spread = random.nextGaussian().toFloat() * SHEATH_SPREAD
            SheathRibbon(spread, 0.4f + 0.6f * random.nextFloat(), 0.5f + 0.5f * random.nextFloat(), random.nextFloat() * 100f)
        }
    }

    private fun easedOut(t: Float): Float = 1f - (1f - t) * (1f - t)

    /** When the white-out has whitened the whole view, a second after the first shell passes through the eye. */
    private fun whitedOutAt(): Float = SHELLS_PASS_AT.min() + WHITE_RISES_SECONDS

    // ---- The Age's own magnetosphere ---------------------------------------------------------------------------

    /**
     * The sheath seen from inside, as the outline round another body is seen from outside: its edge a tight bright
     * line circling the sky [SHEATH_EDGE_AT] out from the sun's bearing, a soft glow inside it, and its nose, toward the
     * front, the brightest of it; streamers flowing back from the nose through the glow.
     */
    private fun sheathOf(sun: Vector3f, glowing: Float, seconds: Float): List<SkyQuad> {
        if (glowing <= 0f) return emptyList()
        val edges = FloatArray(SHEATH_SEGMENTS + 1) { SHEATH_EDGE_AT }
        return discAround(sun, edges, SHEATH_RINGS_AT) { across, phi, _ ->
            val theta = across * SHEATH_EDGE_AT
            val line = exp(-sq((theta - SHEATH_EDGE_AT) / SHEATH_LINE))
            val inside = if (theta < SHEATH_EDGE_AT) exp(-(SHEATH_EDGE_AT - theta) / SHEATH_SOFT_REACH) else 0f
            val nose = sq(1f - across.coerceAtMost(1f))
            val streaming = 1f - STREAMER_SHADE * noiseRound(phi, STREAMER_LOBES, 0f, theta * STREAMER_DEPTH - seconds * STREAMER_PACE)
            val brightness = line * OUTLINE_TIGHT_BRIGHTNESS + (inside * OUTLINE_SOFT_BRIGHTNESS + nose * NOSE_BRIGHTNESS) * streaming
            OUTLINE.dimmed(glowing * brightness).limited()
        }
    }

    /** The bow shock: the same tight line and soft haze as a ring standing off round the sun's bearing, flickering. */
    private fun bowShockOf(sun: Vector3f, glowing: Float, seconds: Float): List<SkyQuad> {
        if (glowing <= 0f) return emptyList()
        val edges = FloatArray(BOW_SEGMENTS + 1) { BOW_AT }
        return discAround(sun, edges, BOW_RINGS_AT) { across, phi, _ ->
            val theta = across * BOW_AT
            val line = exp(-sq((theta - BOW_AT) / BOW_LINE))
            val haze = exp(-sq((theta - BOW_AT) / BOW_HAZE_REACH))
            val flicker = 1f - BOW_FLICKER_SHADE * noiseRound(phi, BOW_FLICKER_LOBES, seconds * BOW_FLICKER_PACE, 0f)
            OUTLINE.dimmed(glowing * (line * OUTLINE_TIGHT_BRIGHTNESS + haze * OUTLINE_SOFT_BRIGHTNESS) * flicker).limited()
        }
    }

    /** The aurora driven down from the poles in the outline's colours, spreading and standing taller until it fills the sky. */
    private fun auroraOf(glowing: Float): Aurora = Aurora(
        colours = AURORA_RAMP,
        glow = AURORA_GLOW,
        breadth = lerp(AURORA_FIRST_BREADTH, 1f, glowing),
        height = lerp(AURORA_FIRST_HEIGHT, 1f, glowing),
        curtains = Aurora.MOST_CURTAINS,
        frequency = 1f,
        elevation = AURORA_ELEVATION,
    )

    /** The aurora's own clock, in ticks, and the trial's second it was last read at. */
    private var auroraTicks = 0.0
    private var auroraLastSeconds = Float.NaN

    /**
     * The aurora's clock at [seconds]: running on with the trial, up to [AURORA_RUSH] times faster as [glowing] comes
     * up, so the display quickens as the front nears without its shape ever jumping. Held when the trial is held.
     */
    private fun auroraClockAt(seconds: Float, glowing: Float): Long {
        val passed = if (auroraLastSeconds.isNaN()) 0f else seconds - auroraLastSeconds
        auroraLastSeconds = seconds
        auroraTicks += passed * TICKS_PER_SECOND * (1f + AURORA_RUSH * glowing)
        return auroraTicks.toLong()
    }

    // ---- The white-out -----------------------------------------------------------------------------------------

    /**
     * White light over the whole view, ground and all, climbing to total within a second of the first shell passing
     * through the eye, for even the faintest edge of it is overwhelming; held past the front's arrival, greying, then
     * black.
     */
    fun drawTheWhiteOut(graphics: GuiGraphicsExtractor, delta: DeltaTracker) {
        val level = Minecraft.getInstance().level ?: return
        val seconds = secondsIn(level, delta.getGameTimeDeltaPartialTick(false)) ?: return
        val since = seconds - FRONT_ARRIVES_SECONDS
        val greysFrom = WHITE_HOLDS_SECONDS
        val blackensFrom = greysFrom + WHITE_GREYS_SECONDS
        val firstPassing = SHELLS_PASS_AT.min()
        val coming = ((seconds - firstPassing) / WHITE_RISES_SECONDS).coerceIn(0f, 1f)
        val goingGrey = smoothstep(greysFrom, blackensFrom, since)
        val gone = smoothstep(blackensFrom, blackensFrom + WHITE_BLACKENS_SECONDS, since)
        val strength = coming * (1f - gone)
        if (strength <= 0f) return
        val shade = 1f - goingGrey * GREYS_TO
        graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), ARGB.colorFromFloat(strength, shade, shade, shade))
    }

    // ---- Shapes on the sky ------------------------------------------------------------------------------------

    /**
     * Quads covering the disc about [axis] out to [edges], the edge's reach at each of their segments round it, with a
     * ring at each of [ringsAt], shares of that reach: so an edge, however it heaves, is a ring of the mesh and drawn by
     * the geometry rather than smeared across it. Each corner is coloured by [colourAt] its share of the reach, its
     * angle round and its segment.
     */
    private fun discAround(
        axis: Vector3f,
        edges: FloatArray,
        ringsAt: List<Float>,
        colourAt: (across: Float, phi: Float, segment: Int) -> Rgba,
    ): List<SkyQuad> {
        val segments = edges.size - 1
        val corners = ringsAt.map { across ->
            List(segments + 1) { segment ->
                val phi = phiOf(segment, segments)
                SkyCorner(directionAround(axis, across * edges[segment], phi), colourAt(across, phi, segment))
            }
        }
        return (0..<ringsAt.size - 1).flatMap { ring ->
            (0..<segments).map { segment ->
                SkyQuad(corners[ring][segment], corners[ring][segment + 1], corners[ring + 1][segment + 1], corners[ring + 1][segment])
            }
        }
    }

    private fun phiOf(segment: Int, segments: Int): Float = 2f * PI_F * segment / segments

    /** The direction [theta] radians out from [axis], [phi] round it from a fixed starting side. */
    private fun directionAround(axis: Vector3f, theta: Float, phi: Float): Vector3f {
        val (pole, across, along) = basisAround(axis)
        return pole.mul(cos(theta)).add(across.mul(cos(phi) * sin(theta))).add(along.mul(sin(phi) * sin(theta)))
    }

    /** [axis] and two directions square to it and to each other, from which angles round it are counted. */
    private fun basisAround(axis: Vector3f): Triple<Vector3f, Vector3f, Vector3f> {
        val pole = Vector3f(axis).normalize()
        val helper = if (abs(pole.y) < 0.9f) Vector3f(UP) else Vector3f(1f, 0f, 0f)
        val across = Vector3f(pole).cross(helper).normalize()
        val along = Vector3f(pole).cross(across).normalize()
        return Triple(pole, across, along)
    }

    /**
     * Smooth noise `0..1` at angle [phi] round a circle, in [lobes] whole lobes so it closes without a seam, slid round
     * by [drift] lobes, and at [depth] along a second, open axis.
     */
    private fun noiseRound(phi: Float, lobes: Int, drift: Float, depth: Float): Float {
        val x = phi / (2f * PI_F) * lobes + drift
        val cellX = floor(x)
        val cellY = floor(depth)
        fun hashed(atX: Float, atY: Float): Float {
            val wrapped = Math.floorMod(atX.toInt(), lobes)
            val mixed = (wrapped * 374761393 + atY.toInt() * 668265263).let { (it xor (it ushr 13)) * 1274126177 }
            return ((mixed xor (mixed ushr 16)) and 0xffff) / 65535f
        }
        fun eased(t: Float) = t * t * (3f - 2f * t)
        val alongX = eased(x - cellX)
        val alongY = eased(depth - cellY)
        val near = lerp(hashed(cellX, cellY), hashed(cellX + 1f, cellY), alongX)
        val far = lerp(hashed(cellX, cellY + 1f), hashed(cellX + 1f, cellY + 1f), alongX)
        return lerp(near, far, alongY)
    }

    /** [noiseRound] in three octaves, each twice as fine and half as strong. */
    private fun fbmRound(phi: Float, lobes: Int, drift: Float, depth: Float): Float =
        noiseRound(phi, lobes, drift, depth) * 0.57f +
            noiseRound(phi, lobes * 2, drift * 2f, depth * 2f) * 0.29f +
            noiseRound(phi, lobes * 4, drift * 4f, depth * 4f) * 0.14f

    private fun lerp(from: Float, to: Float, amount: Float) = from + (to - from) * amount

    private fun sq(x: Float) = x * x

    private fun Rgba.plus(other: Rgba) = Rgba(red + other.red, green + other.green, blue + other.blue, maxOf(alpha, other.alpha))

    /** Each channel held to one, since a colour is packed a byte a channel and one past it spills into the next. */
    private fun Rgba.limited() = Rgba(red.coerceIn(0f, 1f), green.coerceIn(0f, 1f), blue.coerceIn(0f, 1f), alpha.coerceIn(0f, 1f))

    // ---- Squares on the sky ------------------------------------------------------------------------------------

    /** Where a point [across] and [down] from a body's centre lies on its square, as [SkyPainter] places the square. */
    private fun pointOn(facing: Quaternionf, distance: Float, across: Float, down: Float): Vector3f =
        facing.transform(Vector3f(across, distance, down))

    private fun squareAround(facing: Quaternionf, distance: Float, half: Float, colour: Rgba): List<SkyQuad> {
        fun corner(across: Float, down: Float) = SkyCorner(pointOn(facing, distance, across, down), colour)
        return listOf(SkyQuad(corner(-half, -half), corner(half, -half), corner(half, half), corner(-half, half)))
    }

    /** The ring between a square [inner] and a square [outer] half-widths across, each corner coloured by [colourAt]. */
    private fun squareRing(
        facing: Quaternionf,
        distance: Float,
        inner: Float,
        outer: Float,
        colourAt: (direction: Vector3f, isInner: Boolean) -> Rgba,
    ): List<SkyQuad> {
        val unit = listOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f)
        fun corner(index: Int, half: Float, isInner: Boolean): SkyCorner {
            val (across, down) = unit[index % unit.size]
            val direction = pointOn(facing, distance, across * half, down * half)
            return SkyCorner(direction, colourAt(Vector3f(direction).normalize(), isInner))
        }
        return unit.indices.map { side ->
            SkyQuad(corner(side, inner, true), corner(side + 1, inner, true), corner(side + 1, outer, false), corner(side, outer, false))
        }
    }

    /** A cube of squares round the eye, which covers the whole sky whichever way it is looked at. */
    private fun wholeSky(colour: Rgba): List<SkyQuad> {
        val faces = listOf(
            Quaternionf(), Quaternionf().rotationX(PI_F), Quaternionf().rotationX(PI_F / 2f),
            Quaternionf().rotationX(-PI_F / 2f), Quaternionf().rotationZ(PI_F / 2f), Quaternionf().rotationZ(-PI_F / 2f),
        )
        return faces.flatMap { squareAround(it, 1f, 1f, colour) }
    }

    private fun smoothstep(from: Float, to: Float, x: Float): Float {
        val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private val UP = Vector3f(0f, 1f, 0f)
    private const val PI_F = Math.PI.toFloat()
    private const val DEGREES = PI_F / 180f
    private const val BELOW_THE_HORIZON = -0.05f



    /** How many times its own size the sun swells to, and how small it falls in to before it bursts. */
    private const val GIANT = 3f
    private const val COLLAPSED = 0.12f

    /**
     * How unevenly the sun falls in, as how far ahead of or behind its steady fall it may run, and how fast that
     * wanders: small enough against the fall's own pace that it never stops shrinking.
     */
    private const val COLLAPSE_UNEVENNESS = 0.03f
    private const val COLLAPSE_UNEVEN_PACE = 1.2f

    /** A slight tremor over the fall, growing as it goes, and how fast. */
    private const val COLLAPSE_TREMOR = 0.025f
    private const val COLLAPSE_TREMOR_PACE = 6f

    private val SWELLING_COLOURS = listOf(Rgba(1f, 1f, 1f), Rgba(1f, 0.7f, 0.4f), Rgba(1f, 0.38f, 0.22f), Rgba(0.95f, 0.18f, 0.12f))
    private val COLLAPSING_COLOURS = listOf(Rgba(0.95f, 0.18f, 0.12f), Rgba(1f, 0.5f, 0.15f), Rgba(1f, 0.85f, 0.3f), Rgba(1f, 1f, 1f))

    /** The giant's face: how many cells across it is drawn in, how big its cells are, how fast they roil, and how dark and bright they go. */
    private const val GIANT_CELLS = 30
    private const val GIANT_CELL_SCALE = 3f
    private const val GIANT_ROIL = 0.8f
    private const val GIANT_DARKEST = 0.45f
    private const val GIANT_BRIGHTEST = 1.1f

    /**
     * The ring round the giant's edge, as vanilla's sun has round its disc: where it begins, as a share of the way from
     * the middle to the edge, and how bright it is against the middle — a pixel of the disc's six, the pixel round
     * those being the sprite's glow rather than its disc.
     */
    private const val GIANT_RING = 2f / 3f
    private const val GIANT_RING_BRIGHTNESS = 0.93f

    /** How far the day dims as the giant swells, before the collapse takes it to night. */
    private const val GIANT_DIMS = 0.6f

    /** How far the light on the ground reddens toward the giant's at its reddest. */
    private const val GIANT_REDDENS = 0.65f
    private val GIANT_LIGHT = Rgba(1f, 0.5f, 0.38f)

    /** Night, as vanilla's own sky and light have it. */
    private const val NIGHT_SKY_LIGHT_FACTOR = 0.24f
    private const val NIGHT_STARS = 0.5f
    private val NIGHT_SKY = Rgba(0.0f, 0.0f, 0.01f)
    private val NIGHT_FOG = Rgba(0.02f, 0.02f, 0.04f)
    private val NIGHT_LIGHT = Rgba(0.42f, 0.42f, 0.6f)
    private val NIGHT_CLOUDS = Rgba(0.10f, 0.10f, 0.15f)

    private const val FLASH_SECONDS = 3f
    private const val FLASH_REACH = 1.6f
    private const val FLASH_SEGMENTS = 48
    private val FLASH_RINGS_AT = listOf(0f, 0.2f, 0.35f, 0.5f, 0.7f, 0.85f, 1f)

    /** The front's disc is never drawn wider than this, in radians, short of the quarter turn where it would be endless. */
    private const val NEAREST_DRAWN = 1.53f

    /** How far the front has come, of the whole way, when the other bodies begin to glow. */
    private const val GLOW_BEGINS = 0.15f
    private const val GLOW_FULL = 0.75f

    private val THE_DARK = Rgba(0.01f, 0.012f, 0.03f)
    private val NOTHING = Rgba(0f, 0f, 0f)

    /** Sampled from Outer Wilds' own front: its white core, its pale cyan edge and the glow beyond it. */
    private val FRONT_FACE = Rgba(0.99f, 0.98f, 0.99f)
    private val BLINDING = Rgba(1f, 1f, 1f)
    private val FRONT_RIM = Rgba(0.62f, 1.00f, 0.99f)
    private val FRONT_HALO = Rgba(0.35f, 0.73f, 0.87f)
    /** The front's middle, pure blinding white, and where the roiling band round it begins, of its radius. */
    private const val CORE_BRIGHTNESS = 1f
    private const val CORE_ENDS = 0.5f
    private const val OUTER_BRIGHTNESS = 0.7f
    private const val EDGE_BRIGHTNESS = 0.45f

    private const val FAST_SPECKS = 300
    private const val FAST_CLUMPS = 10
    private const val FAST_SEED = 0x5eed_fa57L
    private const val FAST_INNER = 0.55f
    private const val FAST_DEPTH = 0.9f
    private const val FAST_PACE_SPREAD = 0.45f
    /** How fast the fast cloud comes, as a share of the whole way from the sun to the eye each second. */
    private const val FAST_RATE = 0.16f
    private const val FAST_GONE_BY = 5f
    private const val SLOW_SPECKS = 1200
    private const val SLOW_CLUMPS = 26
    private const val SLOW_SEED = 0x5eed_510eL
    private const val SLOW_PACE_SPREAD = 0.3f

    /** The shortest life a speck has, as a share of its cloud's; none outlives its cloud. */
    private const val SHORTEST_LIVED = 0.35f

    /** How much of the end of its own life a speck fades over. */
    private const val SPECK_FADES_OVER = 0.25f


    /** How much faster than the front the slow cloud travels, which holds a gap between them, and how deep it is. */
    private const val SLOW_PACE = 1.3f
    private const val SLOW_INNER = 0.9f
    private const val SLOW_DEPTH = 1f

    /** How many specks gather round the knots, and how far round and out they stray from them. */
    private const val CLUMPED_SHARE = 0.7f
    private const val CLUMP_SPREAD_ROUND = 0.09f
    private const val CLUMP_SPREAD_OUT = 0.1f
    private const val SMALLEST_SPECK = 0.06f * DEGREES
    private const val LARGEST_SPECK = 0.15f * DEGREES
    private const val LEAST_STRETCH = 1.4f
    private const val MOST_STRETCH = 3.2f
    private const val DIMMEST_SPECK = 0.45f
    private const val SPECK_GROWTH = 1f
    private const val SPECK_LUMPS = 3
    private const val SPECK_LUMPINESS = 0.3f
    private const val SPECK_SEGMENTS = 6

    /** A speck's solid body and its feather of light, in shares of its reach, and how much dimmer its rim is than its heart. */
    private const val SPECK_BODY = 0.6f
    private const val SPECK_FEATHER = 0.25f
    private const val SPECK_RIM_DIMS = 0.25f
    private const val SLOW_GONE_BY = 15f
    private const val NEAREST_GLOBULE = 0.98f

    /** How far ahead of the front each shell runs, in shares of the whole way, before their lurching. */
    private val SHELL_LEADS = listOf(0.035f, 0.07f, 0.11f)
    private const val SHELLS_APART = 37.3f
    private const val SHELL_SEGMENTS = 128
    private const val NEAREST_SHELL = 0.999f
    private const val SHELL_PASSING_STEP = 0.02f

    /** How long the white takes to whiten the whole view, from the first shell's passing. */
    private const val WHITE_RISES_SECONDS = 1f
    private val SHELL_RINGS_AT = listOf(0f, 0.5f, 0.85f, 0.94f, 0.98f, 1f, 1.02f, 1.06f, 1.15f)
    private const val SHELLS_APPEAR_FROM = 0.1f
    private const val SHELLS_APPEAR_BY = 0.3f
    private const val SHELL_STEADINESS = 0.4f
    private const val SHELL_LURCH = 0.35f
    private const val SHELL_FLICKER = 0.5f
    private const val SHELL_FLICKER_PACE = 1.7f
    private const val SHELL_FILL = 0.035f
    private const val SHELL_EDGE_BRIGHTNESS = 0.22f
    private const val SHELL_EDGE_SHARE = 0.025f
    private const val EDGE_SOFTNESS = 0.08f






    private const val FRONT_SEGMENTS = 256

    /** Where the front's rings lie, in shares of its edge's reach: few through the white core, many through the roiling band and the edge, then out through the halo. */
    private val FRONT_RINGS_AT: List<Float> =
        listOf(0f, 0.25f, 0.45f) + List(21) { 0.5f + it * 0.025f } + listOf(1.02f, 1.05f, 1.09f, 1.14f, 1.2f, 1.3f, 1.45f, 1.65f, 1.9f)

    /** How far the edge heaves, as a share of the front's radius, far off and arriving. */
    private const val HEAVE_FAR = 0.05f
    private const val HEAVE_NEAR = 0.14f

    /** The relief: how many broad swells round, how fast it turns, how fast each swell rises and falls, how deep it runs in. */
    private const val RELIEF_LOBES = 9
    private const val RELIEF_TURN = 0.03f
    private const val RELIEF_HEAVE = 0.6f
    private const val RELIEF_DEPTH = 3f

    /** How dim the roiling band is in the relief's hollows, of its brightness on the swells. */
    private const val RELIEF_FLOOR = 0.55f

    /** How much brighter the edge and the halo burn where it swells, at a full swell. */
    private const val SWELL_FLARE = 0.8f


    private const val HALO_SHARE = 0.18f
    private const val HALO_BRIGHTNESS = 0.45f
    private const val HALO_UNDER_THE_FACE = 0.6f
    private const val STREAK_LOBES = 40
    private const val STREAK_FLICKER = 0.8f
    private const val STREAKS_FLOOR = 0.45f

    private val FLASH = Rgba(0.62f, 1.00f, 0.99f)
    private const val FLASH_HEART = 0.35f
    private const val FLASH_ROUND = 0.7f

    private const val SILHOUETTE = 0.9f

    /** Where in the front's approach the other bodies are consumed, each at its own point, and how long each takes to go. */
    private const val CONSUMED_FROM = 0.55f
    private const val CONSUMED_BY = 0.85f
    private const val CONSUMING_SECONDS = 1.5f
    private const val CONSUMING_SALT = 11

    /** How much brighter a consumed body's outline flares at its height, toward white. */
    private const val CONSUMED_FLARE = 2.5f

    private const val BURST_SPECKS = 60
    private const val BURST_CLUMPS = 6
    private const val BURST_SEED = 0x5eed_b057L
    private const val BURST_PACE_SPREAD = 0.4f
    private const val BURST_SECONDS = 2.5f
    private const val LONGEST_BURST = 1f
    private const val BURST_REACH = 6f * DEGREES
    private const val BURST_INNER = 0.3f

    /** Where in the front's approach the other suns begin to be stripped, each at its own point, and how long each part takes. */
    private const val STRIPPED_FROM = 0.35f
    private const val STRIPPED_SPREAD = 0.2f
    private const val STRIPPING_SECONDS = 8f
    private const val FLINGING_SECONDS = 10f
    private const val CASTING_OFF_SALT = 23

    /** How far a stripped sun swells, how far toward white it brightens, and how far it is flung across the sky. */
    private const val STRIPPED_SWELLS_TO = 1.8f
    private const val STRIPPED_WHITENS = 0.6f
    private val STRIPPED_GLARE = Rgba(1f, 1f, 1f)
    private const val FLUNG_DEGREES = 25f

    /** A cast-off sun at the end, a bright star: how big, and how bright. */
    private const val STAR_SIZE = 0.6f
    private val LINGERING_STAR = Rgba(0.95f, 0.97f, 1f)

    /** A stripped sun's sheath: how many ribbons, how far round they spread, how long against its rim, how wide, their flicker. */
    private const val SHEATH_RIBBON_COUNT = 28
    private const val SHEATH_SEED = 0x5eed_5ea7L
    private const val SHEATH_SPREAD = 0.7f
    private const val SHEATH_LENGTH = 7f
    private const val SHEATH_WIDTH = 0.12f * DEGREES
    private const val SHEATH_POINTS = 6
    private const val SHEATH_FLICKER = 0.35f
    private const val SHEATH_FLICKER_PACE = 3f
    private val OUTLINE = Rgba(0.62f, 1.00f, 0.99f)
    private const val OUTLINE_TIGHT = 0.12f
    private const val OUTLINE_TIGHT_BRIGHTNESS = 0.9f
    private const val OUTLINE_SOFT = 0.6f
    private const val OUTLINE_SOFT_BRIGHTNESS = 0.35f

    /** How bright an outline is on the side away from the front, of the side facing it. */
    private const val LEE_SIDE = 0.35f

    private const val SHEATH_EDGE_AT = 100f * DEGREES
    private const val SHEATH_SEGMENTS = 128
    private val SHEATH_RINGS_AT: List<Float> = List(16) { it * 0.05f } + List(17) { 0.8f + it * 0.0125f } + listOf(1.02f, 1.05f, 1.1f)
    private const val SHEATH_PAST_THE_EDGE = 10f * DEGREES
    private const val SHEATH_LINE = 1.5f * DEGREES
    private const val SHEATH_SOFT_REACH = 14f * DEGREES
    private const val NOSE_BRIGHTNESS = 0.3f
    private const val STREAMER_LOBES = 18
    private const val STREAMER_DEPTH = 6f
    private const val STREAMER_PACE = 0.8f
    private const val STREAMER_SHADE = 0.45f

    private const val BOW_AT = 32f * DEGREES
    private const val BOW_SEGMENTS = 160
    private val BOW_RINGS_AT: List<Float> = List(25) { 0.6f + it * 0.0333f }
    private const val BOW_LINE = 1f * DEGREES
    private const val BOW_HAZE_REACH = 4f * DEGREES
    private const val BOW_FLICKER_LOBES = 24
    private const val BOW_FLICKER_PACE = 2.5f
    private const val BOW_FLICKER_SHADE = 0.4f

    private val AURORA_RAMP = listOf(Rgba(0.62f, 1.00f, 0.99f), Rgba(0.20f, 0.90f, 0.95f), Rgba(0.45f, 0.40f, 1.00f))
    private const val AURORA_GLOW = 2.5f
    private const val AURORA_FIRST_BREADTH = 0.3f
    private const val AURORA_FIRST_HEIGHT = 0.5f
    private const val AURORA_ELEVATION = 0f
    private const val AURORA_RUSH = 3f
    private const val TICKS_PER_SECOND = 20f

    private const val WHITE_HOLDS_SECONDS = 2f
    private const val WHITE_GREYS_SECONDS = 2f
    private const val WHITE_BLACKENS_SECONDS = 2f
    private const val GREYS_TO = 0.7f

    private const val STREAK_COUNT = 260
    private const val STREAK_SEED = 0x5eed_57eaL
    private const val STREAK_POINTS = 6
    private const val STREAKS_BEGIN = 0.25f
    private const val STREAKS_FULL = 0.7f

    /** How much faster and longer the streaks come as the front arrives, at its arrival. */
    private const val STREAK_RUSH = 2f
    private const val SLOWEST_STREAK = 0.6f
    private const val FASTEST_STREAK = 1.6f
    private const val SHORTEST_STREAK_LENGTH = 6f * DEGREES
    private const val MOST_STREAK_LENGTH = 22f * DEGREES
    private const val NARROWEST_STREAK = 0.06f * DEGREES
    private const val WIDEST_STREAK = 0.16f * DEGREES
    private const val DIMMEST_STREAK = 0.35f

    /** How narrow a streak stays by the sun's bearing, where it would otherwise vanish to a point. */
    private const val STREAK_NEAR_THE_SUN = 0.3f
    private const val STREAK_HALO_WIDENS = 4f
    private const val STREAK_HALO_KEEPS = 0.25f
    private val STREAK = Rgba(0.45f, 0.95f, 1.00f)
}
