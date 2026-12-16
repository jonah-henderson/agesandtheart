package co.voik.agesandtheart.optics

import co.voik.agesandtheart.content.Arcs
import co.voik.agesandtheart.location
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.tags.TagKey
import net.minecraft.util.RandomSource
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.damagesource.DamageType
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3

/**
 * Lasers armed by arc crystal (design §7.4): a pile of arc crystal powering an emitter arms its laser to hurt every
 * creature it passes through, by how much crystal is in it ([hurtFor]), and a charged pile to burn through the blocks
 * it ends against as well, dropping what a pickaxe would. Either needs the light at full strength or more, so half a
 * split laser is harmless.
 *
 * Optical blocks and whatever else is in [WITHSTANDS_LASERS] are never burnt, so a beam can be aimed through a build
 * of them safely; tinted glass, which stops beams, is the backstop.
 */
object ArmedBeams {
    val WITHSTANDS_LASERS: TagKey<Block> = TagKey.create(Registries.BLOCK, "withstands_lasers".location())

    val LASER: ResourceKey<DamageType> = ResourceKey.create(Registries.DAMAGE_TYPE, "laser".location())

    /** How many blocks burnt cost one charge of one block of the crystal arming the laser. */
    const val BURNT_FOR_A_CHARGE = 9

    /** Burnt blocks drop what this would mine from them. */
    private val MINED_AS_BY by lazy { Items.DIAMOND_PICKAXE }

    /** How often an emitter counts the crystal joined to it, which is a walk through the pile. */
    const val COUNTED_EVERY = 10L

    /** What each block of crystal's worth hurts a hit: hits land every half second, so half a heart a second. */
    private const val HURTS_A_CRYSTAL = 0.5f

    /** How long a creature a laser kills is alight as it dies: long enough to die burning, too short to burn. */
    private const val ALIGHT_FOR = 1

    /** The most worth a plain pile counts, which is the least a charged one does. */
    private const val PLAIN_COUNTS_TO = 8

    /** And the most a charged pile counts. */
    private const val CHARGED_COUNTS_TO = 16

    /** The most worth a pile counts toward how fast it burns: thirty-two charged blocks, eight times the least. */
    private const val MOST_BURNING_WORTH = 64

    /** How long a laser at full strength takes to burn through a block, in ticks for each point of its hardness. */
    private const val TICKS_A_HARDNESS = 20f

    /** And at the least, however soft the block. */
    private const val FEWEST_TICKS = 4f

    private const val CRACK_STAGES = 10
    private const val NO_CRACK = -1
    private const val SMOKES_EVERY = 4L
    private const val SPARKS_A_BLOCK_A_TICK = 0.05f
    private const val BURNING_SPARKS_A_BLOCK_A_TICK = 0.14f
    private const val HALF = 0.5
    private const val OFF_THE_FACE = 0.05

    /**
     * The arc the crystal powering the emitter at [pos] gives its laser, beside it or wired to it through copper
     * ([Arcs.crystalWiredTo]), or null where there is none.
     */
    fun arcFrom(level: BlockGetter, pos: BlockPos): Arc? {
        val pile = Arcs.crystalWiredTo(level, listOf(pos))
        if (pile.isEmpty()) return null
        val worth = Arcs.supplyOf(level, pile)
        val isCharged = worth > pile.size
        return Arc(burns = isCharged, hurts = hurtFor(worth, isCharged), armedBy = pos, power = burningPowerFor(worth))
    }

    /**
     * How many times as fast as the least charged pile a pile of crystal [worth] burns: worth against
     * [PLAIN_COUNTS_TO], the least a charged pile counts, up to [MOST_BURNING_WORTH].
     */
    fun burningPowerFor(worth: Int): Float = worth.coerceIn(PLAIN_COUNTS_TO, MOST_BURNING_WORTH).toFloat() / PLAIN_COUNTS_TO

    /**
     * What a laser armed by crystal of [worth] hurts a hit (a charged block is worth two): more for more crystal, and
     * never more from a plain pile than the least from a charged one.
     */
    fun hurtFor(worth: Int, isCharged: Boolean): Float {
        val counted = if (isCharged) worth.coerceIn(PLAIN_COUNTS_TO, CHARGED_COUNTS_TO) else worth.coerceAtMost(PLAIN_COUNTS_TO)
        return HURTS_A_CRYSTAL * counted
    }

    /** Hurts every creature standing in an armed one of [runs], by the crystal arming it. */
    fun harm(level: ServerLevel, runs: List<LightRun>) {
        val armed = runs.filter { it.harm > 0 }
        if (armed.isEmpty()) return
        val source = DamageSource(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(LASER))
        for (run in armed) for (creature in level.standingIn<LivingEntity>(run)) hurt(level, creature, source, run.harm)
    }

    /**
     * Hurts [creature] by [amount] of a laser's [source], alight for the instant a blow that would kill it lands, so it
     * drops what it would cooked, as one dying in fire does. A tick of fire burns nothing of itself.
     */
    fun hurt(level: ServerLevel, creature: LivingEntity, source: DamageSource, amount: Float) {
        val wouldKill = amount >= creature.health + creature.absorptionAmount
        if (wouldKill) creature.remainingFireTicks = maxOf(creature.remainingFireTicks, ALIGHT_FOR)
        creature.hurtServer(level, source, amount)
    }

    /** Sparks along the armed ones of [runs], on the client, so an armed laser is told from one that is safe. */
    fun sparkAlong(level: Level, runs: List<LightRun>, random: RandomSource) {
        for (run in runs) {
            if (run.harm <= 0) continue
            val (start, end) = run.ends()
            val expected = start.distanceTo(end).toFloat() * if (run.burns) BURNING_SPARKS_A_BLOCK_A_TICK else SPARKS_A_BLOCK_A_TICK
            val sparks = expected.toInt() + if (random.nextFloat() < expected % 1f) 1 else 0
            if (sparks == 0) continue
            repeat(sparks) {
                val at = start.lerp(end, random.nextDouble())
                val leap = Vec3(random.nextDouble() - HALF, random.nextDouble() - HALF, random.nextDouble() - HALF).scale(0.1)
                level.addParticle(ParticleTypes.ELECTRIC_SPARK, at.x, at.y, at.z, leap.x, leap.y, leap.z)
            }
        }
    }

    /**
     * One block a source is burning, its light armed by [arc] and smoking [where] it meets it, burning on each tick by
     * [rate] of what a full laser does.
     */
    data class Burn(val where: Vec3, val arc: Arc, val rate: Float) {
        companion object {
            /** The middle of the face of the block at [pos] that light travelling [travelling] meets. */
            fun faceMet(pos: BlockPos, travelling: Direction): Vec3 = Vec3.atCenterOf(pos).subtract(travelling.unitVec3.scale(HALF + OFF_THE_FACE))
        }
    }

    /** What arms a laser, and pays a charge of its crystal for what the laser burns. */
    interface PaysForBurning {
        /** Blocks its light has burnt through since its crystal last paid a charge. */
        var burntSincePaid: Int

        /** One charge from the crystal powering it, for burning done. */
        fun spendACharge(level: ServerLevel)

        /** A block its light burnt through, paid for with a charge every so many. */
        fun burntThrough(level: ServerLevel) {
            burntSincePaid++
            if (burntSincePaid < BURNT_FOR_A_CHARGE) return
            burntSincePaid = 0
            spendACharge(level)
        }
    }

    /**
     * What one source's burning lasers have done so far to the blocks they end against, each block's burn kept until
     * the beam leaves it. Held by what sends the beam, and never saved: a burn starts over on reload.
     *
     * Each block burnt through is paid for by the emitter whose crystal armed it, as [payerAt] finds it, unless [paysOncePerStep]: then the
     * blocks burnt through together on one tick, as a lens's cone burns its whole face, cost one charge between them.
     */
    class Burning(
        private val paysOncePerStep: Boolean = false,
        private val payerAt: (ServerLevel, BlockPos) -> PaysForBurning? = { level, pos -> level.getBlockEntity(pos) as? PaysForBurning },
    ) {
        private val burnt = mutableMapOf<BlockPos, Float>()

        /** Burns on at every block a branch of [path] ends against, burning away those burnt through. */
        fun tick(level: ServerLevel, path: BeamPath) {
            val burningNow = mutableMapOf<BlockPos, Burn>()
            for (hit in path.hits) {
                val arc = hit.light.arc ?: continue
                val rate = hit.light.intensity.toFloat() / Light.FULL * arc.power
                // A beam is followed past what is loaded, where nothing can be burnt.
                if (hit.light.burns && level.isLoaded(hit.pos)) burningNow.putIfAbsent(hit.pos, Burn(Burn.faceMet(hit.pos, hit.travelling), arc, rate))
            }
            burn(level, burningNow)
        }

        /** Burns on at each of [burningNow], burning away those burnt through, and puts out every other burn. */
        fun burn(level: ServerLevel, burningNow: Map<BlockPos, Burn>) {
            for (left in burnt.keys - burningNow.keys) stop(level, left)
            val armersPaying = burningNow.filter { (pos, burn) -> burntThrough(level, pos, burn) }.values.map { it.arc.armedBy }
            if (paysOncePerStep) {
                armersPaying.distinct().forEach { payerAt(level, it)?.spendACharge(level) }
            } else {
                armersPaying.forEach { payerAt(level, it)?.burntThrough(level) }
            }
        }

        /** Every burn put out, as when the source is removed. */
        fun stopAll(level: Level) {
            for (pos in burnt.keys.toList()) stop(level, pos)
        }

        /** Burns on at [pos], and whether that burnt it through. */
        private fun burntThrough(level: ServerLevel, pos: BlockPos, burn: Burn): Boolean {
            val state = level.getBlockState(pos)
            val hardness = state.getDestroySpeed(level, pos)
            if (!canBurn(level, pos, state, hardness)) {
                stop(level, pos)
                return false
            }
            val needed = maxOf(FEWEST_TICKS, hardness * TICKS_A_HARDNESS)
            val done = burnt.getOrDefault(pos, 0f) + burn.rate
            if (done < needed) {
                burnt[pos] = done
                level.destroyBlockProgress(crackId(pos), pos, (done / needed * CRACK_STAGES).toInt().coerceAtMost(CRACK_STAGES - 1))
                if (level.gameTime % SMOKES_EVERY == 0L) smoke(level, burn.where)
                return false
            }
            stop(level, pos)
            Block.dropResources(state, level, pos, level.getBlockEntity(pos), null, ItemStack(MINED_AS_BY))
            level.destroyBlock(pos, false)
            return true
        }

        private fun stop(level: Level, pos: BlockPos) {
            if (burnt.remove(pos) != null) level.destroyBlockProgress(crackId(pos), pos, NO_CRACK)
        }

        private fun canBurn(level: ServerLevel, pos: BlockPos, state: BlockState, hardness: Float): Boolean =
            !state.isAir && hardness >= 0f && !state.`is`(WITHSTANDS_LASERS) && level.getBlockEntity(pos) !is TakesBeams

        private fun smoke(level: ServerLevel, at: Vec3) {
            level.sendParticles(ParticleTypes.SMOKE, at.x, at.y, at.z, 1, 0.1, 0.1, 0.1, 0.01)
        }

        /** One crack per block, whichever source burns it, kept apart from the ids of entities, which are not negative. */
        private fun crackId(pos: BlockPos): Int = -1 - (pos.asLong().hashCode() and Int.MAX_VALUE)
    }
}
