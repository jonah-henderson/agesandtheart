package co.voik.agesandtheart.age.phenomena

import co.voik.agesandtheart.age.aspect.Recurrence
import co.voik.agesandtheart.generation.AgeChunkGenerator
import co.voik.agesandtheart.location
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.Registries
import net.minecraft.server.level.ServerLevel
import net.minecraft.tags.TagKey
import net.minecraft.util.Mth
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.block.Block
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.CollisionContext

/**
 * Steam that bursts from bare rock near whoever is in the Age, above ground or under it (design §5.2.2). Each is a
 * [SteamBurst]; this is how often one opens, and where.
 */
object SteamBursts {

    /** One tick of it: each player here may have one open in rock they could see. */
    fun stir(level: ServerLevel, recurrence: Recurrence, dials: SteamDials) {
        val chance = asIfTeeming(recurrence.often, dials.often) / TICKS_BETWEEN
        for (player in Sampling.watchers(level)) {
            if (level.random.nextDouble() >= chance) continue
            openInSightOf(level, player.eyePosition, dials)
        }
    }

    private fun openInSightOf(level: ServerLevel, eye: Vec3, dials: SteamDials) {
        repeat(PLACES_TRIED) {
            if (openToward(level, eye, anyDirection(level), dials) != null) return
        }
    }

    /** Opens one in the first thing met going [direction] from [from], where that is bare rock with air before it. */
    fun openToward(level: ServerLevel, from: Vec3, direction: Vec3, dials: SteamDials): SteamBurst? {
        val to = from.add(direction.scale(FURTHEST_OPENED))
        val hit = level.clip(ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, CollisionContext.empty()))
        if (hit.type == HitResult.Type.MISS || hit.isInside) return null
        val vent = hit.blockPos
        if (!isBareRock(level, vent) || !level.getFluidState(vent.relative(hit.direction)).isEmpty) return null
        val seconds = dials.seconds + Mth.nextDouble(level.random, -SECONDS_EITHER_WAY, SECONDS_EITHER_WAY)
        return SteamBurst.open(level, vent, hit.direction, dials.reach, seconds.coerceIn(LEAST_SECONDS, MOST_SECONDS), dials.heat)
    }

    /** What [VENTS_STEAM] names, and whatever this Age's own rock is made of. */
    private fun isBareRock(level: ServerLevel, at: BlockPos): Boolean {
        val state = level.getBlockState(at)
        val ageRock = (level.chunkSource.generator as? AgeChunkGenerator)?.generatorSettings()?.value()?.defaultBlock
        val isRock = state.`is`(VENTS_STEAM) || (ageRock != null && state.`is`(ageRock.block))
        return isRock && state.isCollisionShapeFullBlock(level, at)
    }

    private fun anyDirection(level: ServerLevel): Vec3 {
        val random = level.random
        return Vec3(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).normalize()
    }

    /** `#agesandtheart:vents_steam`: the natural rock a burst may open in, never what is only built with. */
    private val VENTS_STEAM: TagKey<Block> = TagKey.create(Registries.BLOCK, "vents_steam".location())

    const val MOST_REACH = 8.0
    const val LEAST_SECONDS = 3.0
    const val MOST_SECONDS = 10.0

    /** How long, on average, between one player's bursts in an ordinary Age that has them: a minute. */
    private const val TICKS_BETWEEN = 1200.0

    /** Near enough that whoever it opens for can hear it warn. */
    private const val FURTHEST_OPENED = 10.0
    private const val PLACES_TRIED = 12
    private const val SECONDS_EITHER_WAY = 1.0
}
