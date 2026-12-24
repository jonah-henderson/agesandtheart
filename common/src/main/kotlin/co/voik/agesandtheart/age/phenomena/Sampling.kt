package co.voik.agesandtheart.age.phenomena

import it.unimi.dsi.fastutil.longs.LongOpenHashSet
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.LightLayer
import net.minecraft.world.level.chunk.LevelChunk
import net.minecraft.world.level.levelgen.Heightmap

/**
 * How a phenomenon acts on a world it does not own: **a rule applied to a random sample of loaded space**
 * (design §5.4).
 *
 * Not our invention — it is how every environmental process Minecraft already has works. Grass spreads, ice
 * forms, fire creeps and snow settles by exactly this, none of them keeping anything between ticks, and
 * `ServerLevel.tickPrecipitation` is the snow and ice pass drawn from one position per chunk every
 * [BETWEEN_CHUNK_SAMPLES] ticks. That number is vanilla's, and it is the reference for what "cheap" costs.
 *
 * **Only the chunks somebody is standing near**, which is not an optimisation but the rule: an Age nobody is
 * in has nothing worth spending a tick on, and the check is what stops this scaling with how many Ages have
 * ever been written.
 */
object Sampling {

    /**
     * The players who count as present in [level]: everyone but spectators.
     *
     * Every phenomenon and the presence gate in `AgeTick.tick` read this, so a spectator alone in an Age
     * draws nothing and advances nothing.
     */
    fun watchers(level: ServerLevel): List<ServerPlayer> = level.players().filterNot { it.isSpectator }

    /** One of [watchers], drawn off `level.random`, or null where nobody counts as present. */
    fun somebody(level: ServerLevel): ServerPlayer? {
        val watching = watchers(level)
        if (watching.isEmpty()) return null
        return watching[level.random.nextInt(watching.size)]
    }

    /**
     * Offers [visit] a position in each chunk near one of the [watchers] that [isLoadedAllRound], this tick, at
     * vanilla's own rate.
     *
     * The position is a *column* — an `(x, z)` with no meaningful height — because every caller so far wants
     * either the surface ([skyward]) or somewhere derived from it, and choosing a height here would be
     * choosing it for all of them.
     */
    fun sweep(level: ServerLevel, times: Int, visit: (LevelChunk, BlockPos) -> Unit) {
        for (player in watchers(level)) {
            val standing = player.chunkPosition()
            for (x in standing.x - CHUNKS_ABOUT..standing.x + CHUNKS_ABOUT) {
                for (z in standing.z - CHUNKS_ABOUT..standing.z + CHUNKS_ABOUT) {
                    val chunk = level.chunkSource.getChunkNow(x, z) ?: continue
                    repeat(times) {
                        if (level.random.nextInt(BETWEEN_CHUNK_SAMPLES) != 0) return@repeat
                        if (!isLoadedAllRound(level, x, z)) return@repeat
                        visit(chunk, level.getBlockRandomPos(x shl CHUNK_BITS, 0, z shl CHUNK_BITS, CHUNK_WIDTH))
                    }
                }
            }
        }
    }

    /**
     * Whether the chunk at [chunkX], [chunkZ] and the eight round it are all loaded, so a block changed at its edge, and
     * the neighbours told of it, wait on no chunk: reading one that is not loaded holds the server until it is generated.
     */
    fun isLoadedAllRound(level: ServerLevel, chunkX: Int, chunkZ: Int): Boolean =
        (chunkX - 1..chunkX + 1).all { x -> (chunkZ - 1..chunkZ + 1).all { z -> level.chunkSource.getChunkNow(x, z) != null } }

    /**
     * The lowest position above the ground at [at]'s column — **and therefore the sky test**.
     *
     * `MOTION_BLOCKING` counts anything solid *or* holding fluid, so its height is by definition the first
     * empty place above everything: the block below it is the topmost thing there is, and a position at or
     * above it is one nothing covers. That single comparison is what tells an inferno which trees can catch,
     * a blizzard where its snow settles, magma rain who is under a roof, and a rising sea where its surface
     * is. **One primitive, not a trick each of them reinvents.**
     */
    fun skyward(level: LevelReader, at: BlockPos): BlockPos =
        at.atY(level.getHeight(Heightmap.Types.MOTION_BLOCKING, at.x, at.z))

    /**
     * How exposed [at] is to the sky, from none of it to all of it — **the one definition of cover** a blizzard's
     * cold and an inferno's burn are both taken off by.
     *
     * **Graded, and off sky light** (Jonah, 2026-09-07), because sky light walks round an overhang and down
     * through a canopy: a lip of rock takes some of it, a stand of trees about half, and a cave or a roofed
     * room all of it. Nothing here knows what a roof *is*; the lighting engine does.
     */
    fun exposureAt(level: LevelReader, at: BlockPos): Float =
        (level.getBrightness(LightLayer.SKY, at).toFloat() / OPEN_TO_THE_SKY).coerceIn(0.0f, 1.0f)

    /** Sky light where nothing covers a place at all. */
    private const val OPEN_TO_THE_SKY = 15.0f

    /** Whether nothing at all covers [at] — the same comparison, asked about a position rather than a column. */
    fun openToTheSky(level: LevelReader, at: BlockPos): Boolean =
        at.y >= level.getHeight(Heightmap.Types.MOTION_BLOCKING, at.x, at.z)

    /**
     * How often a chunk offers up a position, in ticks — **read off vanilla rather than chosen**.
     *
     * `ServerLevel.tickChunk` runs its precipitation pass on `nextInt(48) == 0`, so a chunk answers about
     * once every two and a half seconds. Matching it means a phenomenon costs what vanilla's own weather
     * costs, and that a rate written in a datapack can be reasoned about against something.
     */
    const val BETWEEN_CHUNK_SAMPLES = 48

    /**
     * How far from a player a chunk is worth sampling, in chunks.
     *
     * Short of an ordinary render distance on purpose: what happens where nobody can see it is spent for
     * nothing, and a phenomenon that acts to the edge of the loaded world scales with the server's view
     * distance rather than with the number of people in the Age.
     */
    private const val CHUNKS_ABOUT = 6

    private const val CHUNK_BITS = 4
    private const val CHUNK_WIDTH = 16

    /**
     * Every chunk anybody in this Age can see, closest first.
     *
     * **The view distance rather than a bubble of our own**, because the guarantee worth making is about
     * what can be *seen*: a chunk beyond it may be as stale as it likes and nobody can tell. `getChunkNow`
     * returning null is what filters the rest, so this never loads anything.
     *
     * Closest first is the animation: the near chunks come up on the first tick of a step and the far ones
     * over the second or so after, which reads as the water rushing outward from where you stand.
     */
    fun inViewNearestFirst(level: ServerLevel): List<Long> {
        val reach = level.server.playerList.viewDistance
        val standing = Sampling.watchers(level).map { it.chunkPosition() }
        if (standing.isEmpty()) return emptyList()
        // Packed, and gathered into a set before it is sorted: two players a hundred blocks apart share
        // most of what they can see, and a `ChunkPos` apiece per tick is a few hundred objects a second
        // for a list that is thrown away again.
        val seen = LongOpenHashSet()
        for (eye in standing) {
            for (x in eye.x - reach..eye.x + reach) {
                for (z in eye.z - reach..eye.z + reach) {
                    seen.add(ChunkPos.pack(x, z))
                }
            }
        }
        return seen.toLongArray().sortedBy { packed -> standing.minOf { it.distanceSquared(packed) } }
    }
}
