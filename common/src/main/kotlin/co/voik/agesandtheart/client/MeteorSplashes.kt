package co.voik.agesandtheart.client

import co.voik.agesandtheart.age.phenomena.MeteorSplashPayload
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.particle.TerrainParticle
import net.minecraft.core.BlockPos
import net.minecraft.util.Mth
import net.minecraft.util.RandomSource
import net.minecraft.world.level.block.Blocks
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The spray a meteor throws up coming down in water: a crown flung up and out about where it went in and a column
 * thrown high from the middle, over a few ticks and thinning, of the water's own crumbs washed white to pale blue,
 * as a tornado's spray is ([TornadoSigns]).
 */
object MeteorSplashes {

    private class Splash(val x: Double, val y: Double, val z: Double, var ticksLeft: Int)

    private val splashing = mutableListOf<Splash>()

    fun splash(payload: MeteorSplashPayload) {
        splashing += Splash(payload.x, payload.y, payload.z, SPLASH_TICKS)
    }

    fun tick(minecraft: Minecraft) {
        val level = minecraft.level
        if (level == null || minecraft.isPaused) return
        for (splash in splashing) {
            val share = splash.ticksLeft.toDouble() / SPLASH_TICKS
            repeat((CROWN_A_TICK * share).toInt()) { throwCrown(level, splash) }
            repeat((COLUMN_A_TICK * share).toInt()) { throwColumn(level, splash) }
            splash.ticksLeft -= 1
        }
        splashing.removeAll { it.ticksLeft <= 0 }
    }

    /** Spray flung up and out from a ring about where the body went in. */
    private fun throwCrown(level: ClientLevel, splash: Splash) {
        val random = level.random
        val angle = random.nextDouble() * FULL_TURN
        val out = Mth.nextDouble(random, CROWN_INNER, CROWN_OUTER)
        val outward = Mth.nextDouble(random, CROWN_SLOWEST_OUT, CROWN_FASTEST_OUT)
        val up = Mth.nextDouble(random, CROWN_LOWEST_UP, CROWN_HIGHEST_UP)
        spray(level, random, splash.x + cos(angle) * out, splash.y, splash.z + sin(angle) * out, cos(angle) * outward, up, sin(angle) * outward)
    }

    /** Spray thrown high from the middle, spreading little. */
    private fun throwColumn(level: ClientLevel, splash: Splash) {
        val random = level.random
        val angle = random.nextDouble() * FULL_TURN
        val out = COLUMN_WIDTH * sqrt(random.nextDouble())
        val spread = Mth.nextDouble(random, 0.0, COLUMN_SPREAD)
        val up = Mth.nextDouble(random, COLUMN_LOWEST_UP, COLUMN_HIGHEST_UP)
        spray(level, random, splash.x + cos(angle) * out, splash.y, splash.z + sin(angle) * out, cos(angle) * spread, up, sin(angle) * spread)
    }

    private fun spray(level: ClientLevel, random: RandomSource, x: Double, y: Double, z: Double, xd: Double, yd: Double, zd: Double) {
        val drop = Drop(level, x, y, z, xd, yd, zd, Mth.nextInt(random, SHORTEST_LIFE, LONGEST_LIFE))
        val white = random.nextFloat()
        drop.setColor(Mth.lerp(white, SPRAY_BLUE_RED, 1.0f), Mth.lerp(white, SPRAY_BLUE_GREEN, 1.0f), 1.0f)
        Minecraft.getInstance().particleEngine.add(drop.scale(Mth.nextFloat(random, SMALLEST_DROP, LARGEST_DROP)))
    }

    /** A crumb of water thrown at a velocity of its own, falling as any crumb does. */
    private class Drop(level: ClientLevel, x: Double, y: Double, z: Double, xd: Double, yd: Double, zd: Double, life: Int) :
        TerrainParticle(level, x, y, z, 0.0, 0.0, 0.0, Blocks.WATER.defaultBlockState(), BlockPos.containing(x, y, z)) {

        init {
            this.xd = xd
            this.yd = yd
            this.zd = zd
            lifetime = life
        }
    }

    fun forget() = splashing.clear()

    private const val FULL_TURN = 2.0 * PI

    /** How many ticks a splash goes on throwing, thinning to nothing. */
    private const val SPLASH_TICKS = 6

    /** Drops thrown on a splash's first tick: the crown's and the column's. */
    private const val CROWN_A_TICK = 70.0
    private const val COLUMN_A_TICK = 30.0

    /** The crown: the ring it is thrown from, how fast out and how fast up, in blocks a tick. */
    private const val CROWN_INNER = 0.4
    private const val CROWN_OUTER = 1.6
    private const val CROWN_SLOWEST_OUT = 0.12
    private const val CROWN_FASTEST_OUT = 0.45
    private const val CROWN_LOWEST_UP = 0.35
    private const val CROWN_HIGHEST_UP = 0.8

    /** The column: how wide, how much it spreads, and how fast up — near fifteen blocks at the most. */
    private const val COLUMN_WIDTH = 0.6
    private const val COLUMN_SPREAD = 0.08
    private const val COLUMN_LOWEST_UP = 0.7
    private const val COLUMN_HIGHEST_UP = 1.1

    private const val SHORTEST_LIFE = 30
    private const val LONGEST_LIFE = 50
    private const val SMALLEST_DROP = 1.5f
    private const val LARGEST_DROP = 3.0f

    /** The bluest spray, which runs from this to white. */
    private const val SPRAY_BLUE_RED = 0.7f
    private const val SPRAY_BLUE_GREEN = 0.85f
}
