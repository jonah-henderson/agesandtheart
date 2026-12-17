package co.voik.agesandtheart.optics

import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.block.state.BlockState
import java.util.WeakHashMap

/**
 * What light is doing in one level from one tick to the next: the beams arriving at each block that takes them, and what
 * each emitter feeds into a conduit. Kept here rather than by the blocks, so it is the same for one that is loaded and one
 * that is not, and nothing is handed over, nor goes dark for a tick, as a chunk loads or unloads.
 *
 * It also works the optics that do not tick, where they are joined to some that do (design §7.4): every emitter, merger,
 * collector and capacitor that light could pass between and one that ticks, by beams, conduits and capacitors. Each does
 * what it does when it ticks, as [OpticsMap] knows it, but for what needs the world around it: an armed laser neither
 * hurts nor burns. A line no part of which ticks or is seen ([SeenConduits]) stands still.
 *
 * Read and written on the server thread only. Holds no reference to its level, which it is kept weakly by.
 */
class LevelLight private constructor() {
    private class Fed(val light: Light, val at: Long)

    private val arriving = HashMap<BlockPos, IncomingBeams>()
    private val feeding = HashMap<BlockPos, Fed>()

    /** The optical blocks that ticked, the stations among them, and the conduits somebody rides or sees, each with when it last did. */
    private val awake = HashMap<BlockPos, Long>()

    /**
     * What sends or stores light on every line some part of which ticks, as last looked for. Those that tick themselves
     * are among them, so that one is worked from the very tick it stops.
     */
    private var joined: List<BlockPos> = emptyList()

    private val ticking = Long2BooleanOpenHashMap()
    private var tickingAt = NEVER

    /** How many are worked here now, because they do not tick. */
    fun workedCount(level: ServerLevel): Int = joined.count { !isTicking(level, it) }

    /** Told by each optical block with a block entity, every tick it is loaded and ticks. */
    fun ticked(level: ServerLevel, pos: BlockPos) {
        awake[pos] = level.gameTime
        OpticsMap.of(level).sourceTicked(level, pos)
    }

    /** Told of a conduit whose light somebody is in or sees, or of a station, which keeps its line worked though nothing else near it may tick. */
    fun ridden(level: ServerLevel, conduit: BlockPos) {
        awake[conduit.immutable()] = level.gameTime
    }

    /**
     * A beam from [source] has reached the block at [pos] travelling [travelling], as [light], to count until the end of
     * the next tick; nothing where that block takes none by that face.
     */
    fun beamArrived(level: ServerLevel, source: BlockPos, pos: BlockPos, travelling: Direction, light: Light, diffuse: Boolean) {
        if (!takesBeam(OpticsView(level, OpticsMap.of(level)).getBlockState(pos), travelling)) return
        arriving.getOrPut(pos.immutable()) { IncomingBeams() }.take(source, travelling, light, diffuse, level.gameTime + Beam.HELD_FOR)
    }

    /** The light of the beams arriving at [pos], leaving out any focused by one of [refusing], or null where none is. */
    fun arrivingAt(level: ServerLevel, pos: BlockPos, refusing: Set<BlockPos> = emptySet()): Light? =
        arriving[pos]?.lightAt(level.gameTime, refusing)

    fun isAllDiffuseAt(level: ServerLevel, pos: BlockPos): Boolean = arriving[pos]?.isAllDiffuseAt(level.gameTime) ?: true

    /** Told every tick of what the emitter at [emitter] puts into the conduit at its front, or null where it puts none. */
    fun feeds(level: ServerLevel, emitter: BlockPos, light: Light?) {
        if (light == null) feeding.remove(emitter) else feeding[emitter.immutable()] = Fed(light, level.gameTime)
    }

    /** What the emitter at [emitter] last put into the conduit at its front, this tick or the one before. */
    fun fedBy(level: ServerLevel, emitter: BlockPos): Light? =
        feeding[emitter]?.takeIf { it.at >= level.gameTime - Beam.HELD_FOR }?.light

    /** Whether the blocks at [pos] tick for themselves. */
    fun isTicking(level: ServerLevel, pos: BlockPos): Boolean {
        if (tickingAt != level.gameTime) {
            ticking.clear()
            tickingAt = level.gameTime
        }
        val key = ChunkPos.pack(pos)
        if (!ticking.containsKey(key)) ticking.put(key, level.isPositionTickingWithEntitiesLoaded(key))
        return ticking.get(key)
    }

    /** Once everything loaded has ticked. */
    private fun tick(level: ServerLevel) {
        if (level.gameTime % LOOKED_EVERY == 0L) {
            forgetPast(level)
            joined = Looking(level).joinedToWhatTicks()
        }
        for (pos in joined) if (!isTicking(level, pos)) work(level, pos)
    }

    private fun forgetPast(level: ServerLevel) {
        val before = level.gameTime - Beam.HELD_FOR
        awake.values.removeIf { it < before }
        feeding.values.removeIf { it.at < before }
        arriving.values.removeIf { it.isEmptyAt(level.gameTime) }
    }

    /** Does what the optical block at [pos] would if it ticked. */
    private fun work(level: ServerLevel, pos: BlockPos) {
        val view = OpticsView(level, OpticsMap.of(level))
        val optic = view.opticAt(pos) ?: return
        val state = optic.state
        when (state.block) {
            is CapacitorBlock -> LightNetworks.settleAround(level, pos)
            is BeamMergerBlock -> Beam.deliver(level, pos, BeamMergerBlock.sentBy(level, pos, state))
            is AstriteEmitterBlock -> {
                val facing = state.getValue(AstriteEmitterBlock.FACING)
                val laser = if (optic.isPutOut) null else fedTo(level, pos)?.focusedAt(pos, optic.crystal, arc = null)
                val feedsAConduit = view.getBlockState(pos.relative(facing)).block is OpticalConduitBlock
                feeds(level, pos, laser.takeIf { feedsAConduit })
                if (laser != null && !feedsAConduit) {
                    Beam.deliver(level, pos, Beam.trace(level, pos, facing, laser, Beam.LASER_RANGE, diffuse = false))
                }
            }
            is SunlightCollectorBlock -> {
                val facing = state.getValue(SunlightCollectorBlock.FACING)
                val feedsAConduit = view.getBlockState(pos.relative(facing)).block is OpticalConduitBlock
                val light = if (feedsAConduit) null else GatheredSunlight.remembered(level, optic)
                if (light != null) Beam.deliver(level, pos, Beam.trace(level, pos, facing, light, Beam.DIFFUSE_RANGE, diffuse = true))
            }
        }
    }

    /**
     * What reaches the emitter at [emitter]: the beams at any side but its front that it has not focused already, and what the networks it
     * draws on give it.
     */
    fun fedTo(level: ServerLevel, emitter: BlockPos): Light? =
        Light.together(listOfNotNull(arrivingAt(level, emitter, refusing = setOf(emitter)), LightNetworks.lightFor(level, emitter)))

    /**
     * One look for everything joined to what ticks, however far it goes: out from each block that does by the conduits at
     * its sides, the capacitors beside it, what its beam could reach, lit or not, and whatever's beam could reach it.
     */
    private inner class Looking(private val level: ServerLevel) {
        private val map = OpticsMap.of(level)
        private val view = OpticsView(level, map)
        private val optics = HashSet<BlockPos>()
        private val conduits = HashSet<BlockPos>()
        private val waiting = ArrayDeque<BlockPos>()
        private val feeders = map.Feeders(view)

        fun joinedToWhatTicks(): List<BlockPos> {
            for (pos in awake.keys) if (OpticalConduitBlock.isLaidThrough(view.getBlockState(pos))) lookAlong(pos) else found(pos)
            while (waiting.isNotEmpty() && optics.size < MOST_WORKED) lookFrom(waiting.removeFirst())
            return optics.filter { isWorked(view.getBlockState(it)) }
        }

        private fun found(optic: BlockPos) {
            val isNew = optic !in optics && view.isKnown(optic) && OpticsMap.isRemembered(view.getBlockState(optic))
            if (!isNew) return
            optics += optic
            waiting += optic
        }

        private fun lookFrom(optic: BlockPos) {
            val state = view.getBlockState(optic)
            for (side in OpticalConduitBlock.joiningSides(state)) lookAlong(optic.relative(side))
            if (state.block is CapacitorBlock) CapacitorBlock.clusterAt(view, optic).forEach(::found)
            if (OpticsMap.sendsToward(state) != null) {
                map.wayOf(view, optic).ends.forEach(::found)
            }
            if (Direction.entries.any { takesBeam(state, it) }) feeders.of(optic).forEach(::found)
        }

        private fun lookAlong(conduit: BlockPos) {
            if (conduit in conduits) return
            val network = LightNetworks.networkAt(level, conduit) ?: return
            conduits += network.conduits
            network.endpoints.forEach { found(it.pos) }
        }
    }

    companion object {
        /** How often what is joined to what ticks is looked for, in ticks. */
        private const val LOOKED_EVERY = 10L

        /** Past this many optical blocks none more is looked from. */
        private const val MOST_WORKED = 4096

        private const val NEVER = Long.MIN_VALUE

        private val levels = WeakHashMap<ServerLevel, LevelLight>()

        fun of(level: ServerLevel): LevelLight = levels.getOrPut(level) { LevelLight() }

        /** The end of a server tick, when every level has had its own. */
        fun tick(server: MinecraftServer) {
            if (!server.tickRateManager().runsNormally()) return
            for (level in server.allLevels) levels[level]?.tick(level)
        }

        /** Whether what [state] is takes a beam coming to it travelling [travelling]. */
        fun takesBeam(state: BlockState, travelling: Direction): Boolean = when (state.block) {
            is AstriteEmitterBlock -> travelling.opposite != state.getValue(AstriteEmitterBlock.FACING)
            is DispersionLensBlock -> travelling == state.getValue(DispersionLensBlock.FACING)
            is BeamReceiverBlock -> BeamReceiverBlock.takesBeamTravelling(state, travelling)
            is BeamMergerBlock -> !OpticPorts.refuses(state, travelling)
            else -> false
        }

        /** Whether what [state] is does anything of its own with light, rather than waiting to be asked. */
        private fun isWorked(state: BlockState): Boolean = state.block is CapacitorBlock || OpticsMap.sendsToward(state) != null
    }
}
