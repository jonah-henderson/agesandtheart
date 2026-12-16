package co.voik.agesandtheart.client

import co.voik.agesandtheart.content.BlinkAim
import co.voik.agesandtheart.content.BlinkAimSeen
import co.voik.agesandtheart.content.PhasmiumBlink
import co.voik.ephemeris.Rgba
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.particle.PortalParticle
import net.minecraft.client.particle.SingleQuadParticle
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.data.AtlasIds
import net.minecraft.resources.Identifier
import net.minecraft.util.Mth
import net.minecraft.util.RandomSource
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.Vec3

/**
 * The motes of phasmium boots in the world: a portal's, in phasmium's blue, drawn in about the feet of whoever is
 * aiming a blink, rushing into the portal that takes them, and thrown out of the one that puts them down. The wearer at
 * this client sees those of their aiming only from outside themselves; from within, [BlinkView] stands for them.
 *
 * Vanilla's portal particle is purple and takes no colour, so these are made here rather than by a particle type.
 */
object BlinkMotes {

    /** The other players aiming, by entity id, and the tick each is last known to be. */
    private val othersAiming = mutableMapOf<Int, Int>()
    private var ticks = 0

    fun heard(seen: BlinkAimSeen) {
        othersAiming[seen.player] = ticks + SHOWN_AFTER_A_BEAT
    }

    fun tick(minecraft: Minecraft, isAimingHere: Boolean) {
        val level = minecraft.level ?: return
        if (minecraft.isPaused) return
        ticks++
        othersAiming.values.removeIf { it < ticks }
        for (id in othersAiming.keys) (level.getEntity(id) as? Player)?.let { drawnInTo(level, it) }
        val isSeenFromOutside = !minecraft.options.cameraType.isFirstPerson
        if (isAimingHere && isSeenFromOutside) minecraft.player?.let { drawnInTo(level, it) }
    }

    fun forget() = othersAiming.clear()

    private fun drawnInTo(level: ClientLevel, player: Player) {
        val random = level.random
        repeat(DRAWN_IN_A_TICK) {
            val turn = random.nextDouble() * Mth.TWO_PI
            val out = DRAWN_FROM * (0.5 + random.nextDouble() * 0.5)
            val at = player.position().add(aroundFeet(random), random.nextDouble() * DRAWN_UP_TO, aroundFeet(random))
            val offset = Vec3(Mth.cos(turn) * out, -random.nextDouble(), Mth.sin(turn) * out)
            Minecraft.getInstance().particleEngine.add(DrawnIn(level, at, offset, sprite(random)))
        }
    }

    /** A rush of motes into a portal opening at [middle]. */
    fun drawnIn(level: ClientLevel, middle: Vec3) {
        val random = level.random
        repeat(RUSHED_IN) {
            val turn = random.nextDouble() * Mth.TWO_PI
            val rise = (random.nextDouble() * 2.0 - 1.0) * RUSHES_FROM
            // Vanilla's portal particle starts a block over where it is told and sinks to it.
            val offset = Vec3(Mth.cos(turn) * RUSHES_FROM, rise - 1.0, Mth.sin(turn) * RUSHES_FROM)
            val mote = DrawnIn(level, middle, offset, sprite(random))
            mote.lifetime = RUSHES_FOR + random.nextInt(RUSHES_FOR)
            Minecraft.getInstance().particleEngine.add(mote)
        }
    }

    private fun aroundFeet(random: RandomSource): Double = (random.nextDouble() * 2.0 - 1.0) * ABOUT_THE_FEET

    /** A burst from the face of a portal at [middle], the way it faces. */
    fun thrownOut(level: ClientLevel, middle: Vec3, forward: Vec3) {
        val random = level.random
        val across = Vec3(forward.z, 0.0, -forward.x)
        repeat(THROWN_OUT) {
            val turn = random.nextDouble() * Mth.TWO_PI
            val sideways = Mth.cos(turn).toDouble()
            val upward = Mth.sin(turn).toDouble()
            val out = random.nextDouble()
            val at = middle.add(across.scale(sideways * out * THROWN_ACROSS)).add(0.0, upward * out * THROWN_UP, 0.0)
            val speed = forward.scale(random.nextDouble() * THROWN_FORWARD)
                .add(across.scale(sideways * THROWN_SIDEWAYS)).add(0.0, upward * THROWN_SIDEWAYS, 0.0)
            Minecraft.getInstance().particleEngine.add(ThrownOut(level, at, speed, sprite(random)))
        }
    }

    /** Vanilla's portal particle in phasmium's blue and sooner done: it comes to [at] from [offset] away. */
    private class DrawnIn(level: ClientLevel, at: Vec3, offset: Vec3, sprite: TextureAtlasSprite) :
        PortalParticle(level, at.x, at.y, at.z, offset.x, offset.y, offset.z, sprite) {
        init {
            val tint = phasmium(random)
            setColor(tint.red, tint.green, tint.blue)
            lifetime = LIVES_AT_LEAST + random.nextInt(LIVES_LONGER)
        }

        override fun getLightCoords(partialTick: Float): Int = FULL_BRIGHT
    }

    /** A mote thrown from a portal, slowing and dwindling. */
    private class ThrownOut(level: ClientLevel, at: Vec3, speed: Vec3, sprite: TextureAtlasSprite) :
        SingleQuadParticle(level, at.x, at.y, at.z, sprite) {
        init {
            val tint = phasmium(random)
            setColor(tint.red, tint.green, tint.blue)
            setParticleSpeed(speed.x, speed.y, speed.z)
            lifetime = LIVES_AT_LEAST + random.nextInt(LIVES_LONGER)
            friction = SLOWS
            gravity = 0.0f
            quadSize = THROWN_SIZE * (0.6f + random.nextFloat() * 0.8f)
            hasPhysics = false
        }

        override fun getQuadSize(partialTick: Float): Float =
            quadSize * (1.0f - ((age + partialTick) / lifetime).coerceIn(0.0f, 1.0f))

        override fun getLightCoords(partialTick: Float): Int = FULL_BRIGHT

        override fun getLayer(): Layer = Layer.OPAQUE
    }

    /** Phasmium's blue, some of it lighter, as vanilla varies its portal's purple. */
    private fun phasmium(random: RandomSource): Rgba {
        val blue = Rgba.of(PhasmiumBlink.PHASMIUM_BLUE)
        val lightened = random.nextFloat() * LIGHTENED_BY
        return Rgba(
            Mth.lerp(lightened, blue.red, 1.0f),
            Mth.lerp(lightened, blue.green, 1.0f),
            Mth.lerp(lightened, blue.blue, 1.0f),
        )
    }

    /** One of the eight specks vanilla's portal particle is drawn from, the [which]th. */
    internal fun sprite(which: Int): TextureAtlasSprite =
        Minecraft.getInstance().atlasManager.getAtlasOrThrow(AtlasIds.PARTICLES).getSprite(SPECKS[which])

    private fun sprite(random: RandomSource) = sprite(random.nextInt(SPECKS.size))

    private val SPECKS: List<Identifier> = (0..<8).map { Identifier.withDefaultNamespace("generic_$it") }
    internal val KINDS_OF_SPECK = SPECKS.size

    /** A beat and half another, so one late over the wire leaves no gap. */
    private const val SHOWN_AFTER_A_BEAT = BlinkAim.BEAT + BlinkAim.BEAT / 2

    private const val DRAWN_IN_A_TICK = 3
    private const val ABOUT_THE_FEET = 0.3
    private const val DRAWN_FROM = 1.0
    private const val DRAWN_UP_TO = 0.4

    private const val RUSHED_IN = 30
    private const val RUSHES_FROM = 1.2
    private const val RUSHES_FOR = 5

    private const val THROWN_OUT = 40
    private const val THROWN_ACROSS = 0.6
    private const val THROWN_UP = 0.95
    private const val THROWN_FORWARD = 0.35
    private const val THROWN_SIDEWAYS = 0.08
    private const val THROWN_SIZE = 0.09f
    private const val SLOWS = 0.85f

    private const val LIVES_AT_LEAST = 10
    private const val LIVES_LONGER = 10
    private const val LIGHTENED_BY = 0.6f

    /** Block light and sky light both at fifteen, packed as `LightCoordsUtil` reads them. */
    private const val FULL_BRIGHT = 0xF000F0
}
