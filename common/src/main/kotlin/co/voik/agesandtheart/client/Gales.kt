package co.voik.agesandtheart.client

import co.voik.agesandtheart.AgeConfig
import co.voik.agesandtheart.age.cataclysm.Blast
import co.voik.agesandtheart.age.phenomena.ConeExposure
import co.voik.agesandtheart.age.phenomena.Gale
import co.voik.agesandtheart.age.phenomena.GalePayload
import co.voik.agesandtheart.age.phenomena.Gust
import co.voik.agesandtheart.age.phenomena.Gusts
import co.voik.agesandtheart.client.panel.LinkingPanel
import co.voik.agesandtheart.client.sound.Carrying
import co.voik.agesandtheart.client.sound.SkyLoop
import co.voik.agesandtheart.content.AgeContent
import co.voik.ephemeris.sky.LevelWind
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.resources.Identifier
import net.minecraft.util.Mth
import net.minecraft.world.entity.vehicle.boat.AbstractBoat
import kotlin.math.cos
import kotlin.math.sin

/**
 * What the client has been told about the gale over the Age it stands in ([GalePayload]), a blizzard's wind among
 * them, and what it does with it: the gale blown as the level's wind, the local player and the boat they steer leaned
 * on, the wind heard, and each gust seen and heard coming ([GustSigns]).
 */
object Gales {

    /** What each Age's gale was last told as — the one stood in, and any a panel looks into. */
    private val told = mutableMapOf<Identifier, GalePayload>()

    /**
     * The gale over [level] now, or null — including where the last word was about another Age — with the blast of
     * any end coming to it laid over it, worked out here from the schedule rather than told.
     */
    fun blowingIn(level: ClientLevel): Gale.Blowing? {
        val blast = Impacts.comingTo(level)?.let { Blast.blowingAt(it, level.gameTime.toDouble()) }
        return Blast.over(toldAbout(level)?.blowing, blast)
    }

    /** The gust over [level] now, warning or blowing, or null. */
    fun gustIn(level: ClientLevel): Gust? {
        val heard = toldAbout(level) ?: return null
        if (blowingIn(level) == null) return null
        return heard.gusts.at(level.gameTime)
    }

    private fun toldAbout(level: ClientLevel): GalePayload? = told[level.dimension().identifier()]

    private fun gustsIn(level: ClientLevel): Gusts = toldAbout(level)?.gusts ?: Gusts.NONE

    fun remember(payload: GalePayload) {
        told[payload.age] = payload
    }

    /** For a client leaving a server, whose Age ids mean nothing on the next. */
    fun forget() {
        told.clear()
        inTheWind = ConeExposure.Remembered()
        felt = Easing()
        howlSwell = NOTHING_LEFT
        blewIn = null
        blewOverThePanel = null
    }

    private var inTheWind = ConeExposure.Remembered()

    /** What the body feels of the wind, easing towards its reading. */
    private var felt = Easing()

    /** The level this client last blew a gale over, so the wind it laid there can be lifted when the gale goes. */
    private var blewIn: ClientLevel? = null

    /**
     * The gale blown as [client]'s level's wind, gust and all, and the signs of a gust coming. Each tick rather than
     * on the payload, since a gust comes and goes between two of them.
     */
    fun blow(client: Minecraft) {
        val level = client.level
        val blowing = level?.let(::blowingIn)
        if (level == null || blowing == null) {
            blewIn?.let { LevelWind.blowInstead(it, null) }
            blewIn = null
            howlSwell = NOTHING_LEFT
            return
        }
        val gust = gustIn(level)
        LevelWind.blowInstead(level, Gale.windOf(blowing, gust))
        blewIn = level
        if (!client.isPaused) howlSwell = maxOf(gust?.presence ?: NOTHING_LEFT, howlSwell - DIES_AWAY_EACH_TICK)
        val player = client.player
        if (gust != null && player != null && !client.isPaused) {
            GustSigns.show(level, player, Gale.drivingDegrees(blowing, gust), gust, blowing.lying)
        }
        val blast = Impacts.comingTo(level)?.let { Blast.blowingAt(it, level.gameTime.toDouble()) }
        if (blast != null && player != null && !client.isPaused) {
            GustSigns.showSteady(level, player, blast.bearingDegrees, blast.lying * minOf(blast.fury, BLAST_SIGNS_AT_MOST))
        }
    }

    /** The panel's level this client last blew a gale over, so its wind can be lifted when the gale or the panel goes. */
    private var blewOverThePanel: ClientLevel? = null

    /**
     * The gale over the Age a panel shows, blown as that level's wind, so its clouds race and its rain leans as the
     * Age's do. A panel onto the level stood in is [blow]'s already.
     */
    fun blowOverThePanel(client: Minecraft) {
        val shown = LinkingPanel.showingLevel?.takeIf { it.dimension() != client.level?.dimension() }
        val blowing = shown?.let(::blowingIn)
        if (shown == null || blowing == null) {
            blewOverThePanel?.takeIf { it.dimension() != client.level?.dimension() }?.let { LevelWind.blowInstead(it, null) }
            blewOverThePanel = null
            return
        }
        LevelWind.blowInstead(shown, Gale.windOf(blowing, gustIn(shown)))
        blewOverThePanel = shown
    }

    /**
     * The gale leaning on the local player, or on the boat they steer, as exposed as they stand: here rather than on
     * the server because a client moves its own player and its own boat. A player crouching on the ground holds
     * against a gust and feels only the steady lean.
     */
    fun push(client: Minecraft) {
        val level = client.level ?: return
        val player = client.player ?: return
        val blowing = blowingIn(level) ?: return
        if (client.isPaused) return
        val isHoldingOn = player.isShiftKeyDown && player.onGround()
        val gust = gustIn(level).takeUnless { isHoldingOn }
        val strength = Gale.pushStrength(AgeConfig.windStrength.get(), blowing, gustsIn(level), gust)
        val driving = Gale.drivingDegrees(blowing, gust)
        val towardsX = cos(Math.toRadians(driving))
        val towardsZ = sin(Math.toRadians(driving))
        val exposed = felt.towards(
            Gale.exposureAt(level, player.blockPosition(), inTheWind.read(level, player.eyePosition, ConeExposure.upwindAt(driving))),
        )
        val boat = player.vehicle as? AbstractBoat
        val isSteeringABoat = boat != null && boat.controllingPassenger === player
        if (boat != null && isSteeringABoat) {
            val push = Gale.windPush(strength, exposed, Gale.ORDINARY_FRICTION) * SAILING
            boat.deltaMovement = boat.deltaMovement.add(towardsX * push, 0.0, towardsZ * push)
            return
        }
        val isOutOfTheWind = player.isSpectator || player.abilities.flying || player.isPassenger || player.isInWater
        if (isOutOfTheWind) return
        val friction = if (player.onGround()) {
            level.getBlockState(player.blockPosBelowThatAffectsMyMovement).block.friction
        } else {
            Gale.ORDINARY_FRICTION
        }
        val push = Gale.windPush(strength, exposed, friction)
        player.deltaMovement = player.deltaMovement.add(towardsX * push, 0.0, towardsZ * push)
    }

    /**
     * The wind heard while a gale blows: an open and a sheltered loop crossfaded by the sky over the player, **both at
     * once** (Jonah, 2026-09-07), since cover comes in degrees and a switch put a hard cut on every doorway, and a howl
     * under each gust. How open is **the sky over them, not the wind's cone** (Jonah, walk 2026-10-06), so a lee that
     * keeps the snow off still has the wind howling past it. **A blizzard's wind is heard as a blizzard's**, its own
     * pair rather than the gale's, and the pair changes over when the snow comes or goes.
     */
    val LOOPS: List<SkyLoop> by lazy {
        listOf(
            SkyLoop(AgeContent.GALE_EXPOSED, Carrying.Open) { level, _ -> galeLoudness(level) },
            SkyLoop(AgeContent.GALE_SHELTERED, Carrying.Sheltered) { level, _ -> galeLoudness(level) },
            SkyLoop(AgeContent.BLIZZARD_EXPOSED, Carrying.Open) { level, _ -> blizzardLoudness(level) },
            SkyLoop(AgeContent.BLIZZARD_SHELTERED, Carrying.Sheltered) { level, _ -> blizzardLoudness(level) },
            SkyLoop(AgeContent.GUST, Carrying.ThroughARoof(MUFFLED), pitch = { howlPitch() }) { level, _ ->
                howlLoudness(level)
            },
        )
    }

    /**
     * How loud the gale's wind is before shelter takes its share, where a gale of the Age's own blows and the snow is
     * or is not falling as [isSnowing] says: an asteroid's blast blows with the rest, but is heard by its own
     * ([ImpactLoops]).
     */
    private fun windLoudness(level: ClientLevel, isSnowing: Boolean): Float? {
        val blowing = galeOfItsOwnIn(level) ?: return null
        if (isSnowingIn(level) != isSnowing) return null
        return (blowing.lying * (QUIETEST + (LOUDEST - QUIETEST) * blowing.fury)).toFloat()
    }

    /**
     * How far the howl has swelled: with each gust through its warning, loudest as it hits, and dying away after it,
     * never quicker than [HOWL_DIES_AWAY_TICKS] allow.
     */
    private var howlSwell = NOTHING_LEFT

    /** How loud the howl is before cover takes its share, rising in pitch with its swell: muffled through a wall. */
    private fun howlLoudness(level: ClientLevel): Float? {
        val blowing = galeOfItsOwnIn(level) ?: return null
        if (howlSwell <= NOTHING_LEFT) return null
        return (howlSwell * blowing.lying * LOUDEST_HOWL).toFloat()
    }

    private fun howlPitch(): Float = Mth.lerp(howlSwell.toFloat(), LOWEST_PITCH, HIGHEST_PITCH)

    private fun galeOfItsOwnIn(level: ClientLevel): Gale.Blowing? = toldAbout(level)?.blowing

    private fun galeLoudness(level: ClientLevel): Float? = windLoudness(level, isSnowing = false)

    private fun blizzardLoudness(level: ClientLevel): Float? = windLoudness(level, isSnowing = true)

    private fun isSnowingIn(level: ClientLevel): Boolean = Storms.blowingIn(level) != null

    /** How thick the signs of an asteroid's blast are at their thickest, as a multiple of a gust's at its height. */
    private const val BLAST_SIGNS_AT_MOST = 4.0

    /** How much more a boat takes of the gale than a walker, its side being a sail of sorts. */
    private const val SAILING = 0.5

    private const val QUIETEST = 0.4
    private const val LOUDEST = 0.9

    private const val LOUDEST_HOWL = 1.0
    private const val NOTHING_LEFT = 0.0

    /** How many ticks the loudest howl takes to die away: three seconds. */
    private const val HOWL_DIES_AWAY_TICKS = 60.0
    private const val DIES_AWAY_EACH_TICK = 1.0 / HOWL_DIES_AWAY_TICKS
    private const val MUFFLED = 0.3f
    private const val LOWEST_PITCH = 0.7f
    private const val HIGHEST_PITCH = 1.3f
}
