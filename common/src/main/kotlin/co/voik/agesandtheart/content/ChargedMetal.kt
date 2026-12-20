package co.voik.agesandtheart.content

import co.voik.agesandtheart.advancement.AgeTriggers
import co.voik.agesandtheart.compat.CarriedBlocksView
import co.voik.agesandtheart.compat.CarriedStructure
import co.voik.agesandtheart.compat.CarriedStructures
import co.voik.agesandtheart.location
import kotlin.math.roundToLong
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.DustParticleOptions
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.util.RandomSource
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.damagesource.DamageType
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Items
import java.util.WeakHashMap
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.SignalGetter
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.CollisionContext

/**
 * What a block of arc crystal actually *does* to the metal around it (design §7.1.2) — iron pulls, gold
 * pushes, and bare copper bites.
 *
 * **The reckoning is [Arcs] and this is only the applying**, which is the split worth keeping: what a run
 * is and how well fed it is can be asked of any `BlockGetter` with no level ticking, and everything here
 * needs a server, a clock and entities to move.
 *
 * **Driven from the players outward, not from the blocks in.** A machine matters where somebody can feel
 * it, and chunks only tick near players anyway — so the search starts at each player, dismisses nearly
 * every section off its palette ([Arcs.crystalsNear]), and the machines it finds then reach out to
 * whatever is in range. That way the cost scales with how many people are about rather than with how much
 * crystal has ever been laid.
 *
 * **A field is the strongest run over you, never the sum of them** ([Arcs.strongest]'s rule, pooled here
 * across crystals): two arrays crossing are two descriptions of one charge reaching one place, and adding
 * them would pay a builder twice for a field they can only see once.
 */
object ChargedMetal {

    /**
     * One turn of every charged machine anybody is standing near.
     *
     * Called from `CommonSetup.serverTick`, beside `AgeTick.tick`. Not inside
     * `AgeTick`, deliberately — that walks Ages only, and a machine built at home out of crystal
     * carried back through a book has to work exactly as well as one built where the crystal fell.
     */
    fun stir(server: MinecraftServer) {
        for (level in server.allLevels) {
            // **Found on a slow beat, applied every tick**, and the split is what makes a field feel like
            // one. Reading the world is the expensive half — a palette scan per player — and pushing what
            // was found is nearly free, so shoving once every five ticks bought nothing and cost the
            // whole feel of it: an entity took a yank, then four ticks of drag, then another yank. The
            // machines are cached between beats and the force goes on every tick at a fifth the size.
            //
            // **One clock, and it is the level's own.** A bite is timed off `gameTime` too, and that only
            // means anything if one counter decides both — `server.tickCount` is a different number that
            // merely happens to advance alongside it, and stands still in neither of the same cases.
            if (level.gameTime % LOOKED_FOR_EVERY == 0L) standing[level] = builtIn(level) + carriedThrough(level)
            val machines = standing[level].orEmpty().filterNot { it.ground.isGone }
            if (machines.isNotEmpty()) drive(level, machines)
        }
    }

    /**
     * Every machine anybody is near, as it stands this moment.
     *
     * **Stale by up to [LOOKED_FOR_EVERY] ticks, deliberately.** A run whose crystal was just mined goes
     * on pulling for a fifth of a second; the alternative is reading the world every tick to catch a case
     * a player cannot perceive.
     */
    private fun builtIn(level: ServerLevel): List<Machines> {
        // Deduplicated across players before anything is driven, or a machine two people are standing
        // near would pull twice as hard as the one machine a builder laid.
        val crystals = LinkedHashSet<BlockPos>()
        for (player in level.players()) {
            if (player.isSpectator) continue
            crystals += Arcs.crystalsNear(level, player.position(), LOOKED_FOR_WITHIN)
        }
        return listOfNotNull(drivenBy(crystals, Ground.Standing(level)))
    }

    /**
     * Every machine anybody is near on something moving, which are the same machines by the same rules, read among the
     * blocks being carried and felt wherever those now are.
     */
    private fun carriedThrough(level: ServerLevel): List<Machines> {
        val players = level.players().filterNot { it.isSpectator }
        val structures = players
            .flatMap { CarriedStructures.near(level, AABB.ofSize(it.position(), LOOKED_FOR_WITHIN * 2, LOOKED_FOR_WITHIN * 2, LOOKED_FOR_WITHIN * 2)) }
            .distinctBy { it.carrier }
        return structures.mapNotNull { structure ->
            val crystals = structure.blocks.values.filter { it.state().`is`(AgeContent.ARC_CRYSTAL_BLOCK_BLOCK) }.map { it.pos() }
                .filter { at -> players.any { it.position().closerThan(structure.toTheWorld(Vec3.atCenterOf(at)), LOOKED_FOR_WITHIN) } }
            drivenBy(crystals, Ground.Carried(level, structure))
        }
    }

    /** What [crystals] drive where they stand, or null where that is nothing. */
    private fun drivenBy(crystals: Collection<BlockPos>, ground: Ground): Machines? {
        if (crystals.isEmpty()) return null
        val pulling = mutableListOf<Arcs.Run>()
        val pushing = mutableListOf<Arcs.Run>()
        val biting = mutableListOf<Arcs.Run>()
        // **A redstone signal switches a crystal off**, which is the whole of the control surface: the
        // machine is the arrangement, so the only thing left to say about it is whether it is live.
        //
        // **It switches one crystal, not a pile**, and that is narrower than it sounds. A run is walked
        // from metal adjacent to its driver, so the switch is whichever crystal actually touches the
        // machine — one crystal on a bar, or a bank with a single face on it, both go dead outright, but a
        // bank with several blocks against the same bar hands the run to the next one along. Left as it is
        // pending playtesting (Jonah, 2026-09-09); the fork if it proves fiddly is to kill the whole pile.
        //
        // Handed to the election rather than only checked here. Skipping a powered crystal at this level
        // alone let it go on *winning* the driver election for a bar it then refused to drive, so a lever
        // on one end of a shared run silently killed the whole run — the crystal at the other end could
        // never take it over.
        val blocks = ground.blocks
        val live = { at: BlockPos -> !blocks.hasNeighborSignal(at) }
        for (at in crystals) {
            if (!live(at)) continue
            pulling += Arcs.runsDrivenFrom(blocks, at, Arcs::attracts, live)
            pushing += Arcs.runsDrivenFrom(blocks, at, Arcs::repels, live)
            // **And nothing special for a charged one** (Jonah, 2026-09-09). A charged crystal powers
            // copper exactly as an ordinary one does and is simply worth twice as much doing it — and
            // since a lightning rod *is* copper, a rod stood on a pile is already a conducting mass of one
            // block driven by the crystal under it. Every arrangement the design describes falls out of
            // the rules that were here; the only thing the lightning does that is its own is [struck].
            Arcs.massDrivenFrom(blocks, at, live)?.let { biting += it }
        }
        val drivesAnything = pulling.isNotEmpty() || pushing.isNotEmpty() || biting.isNotEmpty()
        return if (drivesAnything) Machines(ground, pulling, pushing, biting) else null
    }

    /** What a level is standing on, between beats. Server-side only, so a plain weak map does. */
    private val standing = WeakHashMap<Level, List<Machines>>()

    /**
     * What a machine's blocks are part of: the level, or something carried through it, whose places are its own and are
     * turned to the world's to be felt.
     */
    private sealed interface Ground {
        val blocks: SignalGetter

        /** Whether it is no longer there, as a structure set down since is not. */
        val isGone: Boolean

        fun toTheWorld(here: Vec3): Vec3

        /** [heading], a direction here, as the world has it. */
        fun turnedToTheWorld(heading: Vec3): Vec3

        /** Whatever [wanted] is in [box], a box here. */
        fun entitiesIn(box: AABB, wanted: (Entity) -> Boolean): List<Entity>

        /** [entity]'s box as it is here. */
        fun boxOf(entity: Entity): AABB

        fun spendACharge(crystals: Collection<BlockPos>)

        class Standing(private val level: ServerLevel) : Ground {
            override val blocks: SignalGetter get() = level
            override val isGone: Boolean get() = false
            override fun toTheWorld(here: Vec3): Vec3 = here
            override fun turnedToTheWorld(heading: Vec3): Vec3 = heading
            override fun entitiesIn(box: AABB, wanted: (Entity) -> Boolean): List<Entity> = level.getEntities(null as Entity?, box, wanted)
            override fun boxOf(entity: Entity): AABB = entity.boundingBox
            override fun spendACharge(crystals: Collection<BlockPos>) = Arcs.spendACharge(level, crystals)
        }

        class Carried(private val level: ServerLevel, private val structure: CarriedStructure) : Ground {
            override val blocks: SignalGetter = CarriedBlocksView(structure)
            override val isGone: Boolean get() = !structure.carrier.isAlive
            override fun toTheWorld(here: Vec3): Vec3 = structure.toTheWorld(here)
            override fun turnedToTheWorld(heading: Vec3): Vec3 = structure.turnedToTheWorld(heading)

            override fun entitiesIn(box: AABB, wanted: (Entity) -> Boolean): List<Entity> =
                level.getEntities(structure.carrier, structure.aroundInTheWorld(box)) { wanted(it) && boxOf(it).intersects(box) }

            /** As wide and as tall as it is in the world, about where its middle is here, however the structure is turned. */
            override fun boxOf(entity: Entity): AABB {
                val box = entity.boundingBox
                return AABB.ofSize(structure.fromTheWorld(box.center), box.xsize, box.ysize, box.zsize)
            }

            override fun spendACharge(crystals: Collection<BlockPos>) = Arcs.spendACharge(structure, crystals)
        }
    }

    private class Machines(
        val ground: Ground,
        val pulling: List<Arcs.Run>,
        val pushing: List<Arcs.Run>,
        val biting: List<Arcs.Run>,
    )

    private fun drive(level: ServerLevel, machines: List<Machines>) {
        field(level, machines.flatMap { machine -> machine.pulling.map { it to machine.ground } }, TOWARD)
        field(level, machines.flatMap { machine -> machine.pushing.map { it to machine.ground } }, AWAY)
        val showing = level.gameTime % LOOKED_FOR_EVERY == 0L
        for (machine in machines) for (run in machine.biting) {
            val rods = Arcs.rodsOn(machine.ground.blocks, run.blocks)
            // On the slow beat rather than every tick: a live assembly says it is live whether or not
            // there is anything standing in it, and saying so sixty times a second would be a light.
            if (showing) showItIsLive(level, machine.ground, run, rods)
            bite(level, machine.ground, run, rods)
        }
    }

    /**
     * The pull or the push, applied once to everything either kind of run reaches.
     *
     * **Gathered per entity before anything is moved**, because the rule is the strongest run rather than
     * all of them: applying each run as it is found would have summed them, and a builder cannot see a sum.
     */
    private fun field(level: ServerLevel, runs: List<Pair<Arcs.Run, Ground>>, sense: Double) {
        if (runs.isEmpty()) return
        val over = HashMap<Entity, MutableMap<Arcs.Run, Ground>>()
        for ((run, ground) in runs) {
            val beam = beamOf(run) ?: continue
            // Spectators only are exempt. A creative player is *not*, and that is deliberate: creative is how
            // this gets looked at, and a field somebody cannot feel while testing it is a field nobody can tune.
            for (entity in ground.entitiesIn(beam) { !it.isSpectator }) {
                if (isCaged(entity)) {
                    if (entity is ServerPlayer) AgeTriggers.CAGED_FROM_A_FIELD.trigger(entity)
                    continue
                }
                over.getOrPut(entity) { mutableMapOf() }[run] = ground
            }
        }
        // **[Arcs.strongest] rather than a second max written here.** The rule that a field is the best
        // single run and never a sum is stated once, in the place that explains it; reimplementing the
        // comparison inline left the documented rule and the applied rule as two pieces of code.
        for ((entity, reaching) in over) Arcs.strongest(reaching.keys)?.let { shove(entity, it, reaching.getValue(it), sense) }
        if (level.gameTime % LOOKED_FOR_EVERY == 0L) runs.forEach { (run, ground) -> showTheBeam(level, ground, run, sense) }
    }

    /**
     * **Along the run's own axis and nothing else** (Jonah, 2026-09-09) — never toward the nearest metal.
     *
     * A field that pulled from every direction is more like a magnet and much harder to build with: two
     * arrays near one another produce a resultant nobody can predict from looking at them. Reading a run
     * as a *beam* out of its own end makes the shape of a build the shape of its field literally —
     * `crystal crystal iron iron iron` throws three blocks of pull straight out of the last iron and
     * nothing at all to the side of it, so overlapping two is a question about two lines rather than about
     * two force fields.
     *
     * **A one-block beam is not as tight as it sounds.** Entities are gathered by box overlap, so anything
     * whose own width touches the column is caught — about a block and a half of catch for an ordinary
     * mob. Wanting a wider field means laying more runs, which is the sink working rather than a tax.
     *
     * It falls off down the beam, so the far end is a nudge and the mouth of it is a yank.
     */
    private fun shove(entity: Entity, run: Arcs.Run, ground: Ground, sense: Double) {
        val along = alongOf(run, ground) ?: return
        // **The same everywhere in the beam** (Jonah, 2026-09-09). It used to fall off down the length,
        // which is the physics and the wrong call: what a builder can see is where the field starts and
        // stops, not that it is two thirds as strong three blocks in, so the gradient only made the reach
        // feel shorter than it is. In or out is the whole of it.
        val strength = PULL_AT_ONE_TO_ONE * run.force.coerceAtMost(MOST_FORCE)
        // Attraction hauls back *up* the beam toward the metal; repulsion drives on down it.
        val shoved = along.scale(-sense * strength)
        entity.push(shoved)
        // A field that holds you up breaks your fall, as hay or slime does: vanilla charges a landing by the
        // height fallen rather than the speed it lands at, so slowing the descent alone saved nothing.
        if (shoved.y > 0) entity.resetFallDistance()
        // A server that moves a player has to say so, or their own client puts them straight back — the
        // same flag an explosion sets.
        if (entity is ServerPlayer) {
            entity.syncVelocity = true
            val trigger = if (sense == TOWARD) AgeTriggers.PULLED_BY_LIVE_IRON else AgeTriggers.PUSHED_BY_LIVE_GOLD
            trigger.trigger(entity)
        }
    }

    private fun alongOf(run: Arcs.Run, ground: Ground): Vec3? =
        run.along?.let { ground.turnedToTheWorld(Vec3.atLowerCornerOf(it.unitVec3i)) }

    /**
     * What a charged mass of copper does to whatever is in reach of it.
     *
     * **Both halves scale with the same ratio**, which is what the design asks of it: much crystal over
     * little copper gives fast deadly bursts, and a little spread over a lot gives slow light ones down to
     * a floor. One crystal to one copper block is the anchor — about half a heart a second, noticeably
     * better than a snow golem and no more.
     *
     * **The rate is read off the clock rather than remembered per victim.** A machine that kept a cooldown
     * per entity would need bookkeeping that goes stale the moment something despawns; the world's own
     * clock says the same thing and forgets nothing.
     */
    private fun bite(level: ServerLevel, ground: Ground, run: Arcs.Run, rods: Set<BlockPos>) {
        val force = run.force.coerceAtMost(MOST_FORCE)
        if (level.gameTime % bitesEvery(force) != 0L) return
        val hurt = bitesFor(force)
        val source = DamageSource(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(ARC_CURRENT))
        // **A mast adds range; it does not replace the contact.** A rod turns a fence into a turret, so
        // the fence has to go on being a fence — leaning on the metal itself was still a way to be hurt
        // before anybody stood a rod on it and stays one afterwards.
        val struck = (touching(ground, run) + thrownAt(level, ground, rods))
            .filter { it.hurtServer(level, source, hurt) }
        if (struck.isEmpty()) return
        val from = throwsFrom(ground, rods, run, struck.first().position())
        for (entity in struck) ArcBolt.thrown(level, from, entity.boundingBox.center)
        struck.filter { it !is Player && it.isDeadOrDying }.forEach { creditTheKill(level, it) }
        spendACharge(ground, run)
    }

    /** Credits a kill to each player within [CREDITED_WITHIN] of the victim, since a bite has no attacker. */
    private fun creditTheKill(level: ServerLevel, victim: Entity) {
        for (player in level.players()) {
            if (player.isSpectator) continue
            if (player.distanceToSqr(victim) <= CREDITED_WITHIN * CREDITED_WITHIN) AgeTriggers.KILLED_WITH_LIVE_COPPER.trigger(player)
        }
    }

    /**
     * Where a bite is drawn from — the tip of the mast, or the nearest metal where there is none.
     *
     * The charge leaves from the highest thing on the assembly, which is what a rod is for and what makes
     * a turret read as a turret; a bare fence bites from wherever you are leaning on it.
     */
    private fun throwsFrom(ground: Ground, rods: Set<BlockPos>, run: Arcs.Run, victim: Vec3): Vec3 {
        fun middleOf(block: BlockPos) = ground.toTheWorld(Vec3.atCenterOf(block))
        val tip = rods.map(::middleOf).maxByOrNull { it.y }
        return tip ?: run.blocks.map(::middleOf).minBy { it.distanceToSqr(victim) }
    }

    /**
     * **That an assembly is live, said by the assembly itself.**
     *
     * A charged machine is otherwise indistinguishable from a decorative one until it hurts somebody,
     * which is the wrong moment to find out. Sparse and random rather than steady — a few blocks of the
     * mass a turn, on the vanilla random-tick feel — so a long fence twinkles rather than glows.
     */
    private fun showItIsLive(level: ServerLevel, ground: Ground, run: Arcs.Run, rods: Set<BlockPos>) {
        for (block in run.blocks) {
            if (level.random.nextInt(A_BLOCK_SPARKS_ONE_TURN_IN) != 0) continue
            val at = ground.toTheWorld(sparkOn(ground.blocks, block, level.random) ?: continue)
            level.sendParticles(ARC_GREEN, at.x, at.y, at.z, ONE_SPARK, NONE, NONE, NONE, NONE)
        }
        // **And every rod's own point, every turn.** A mast is the business end and the one part of a
        // build a player is meant to read at a glance, so it does not twinkle — it burns.
        for (rod in rods) {
            val point = ground.toTheWorld(pointOf(ground.blocks, rod))
            level.sendParticles(
                ParticleTypes.ELECTRIC_SPARK,
                point.x,
                point.y,
                point.z,
                SPARKS_AT_A_TIME,
                AT_THE_POINT,
                AT_THE_POINT,
                AT_THE_POINT,
                SPARK_SPEED,
            )
        }
    }

    /**
     * Where [block] shows a spark: its middle where it can be seen into, as bars and grates can, or else just off one of
     * its faces that nothing covers, at random; null where every face is covered.
     */
    private fun sparkOn(blocks: BlockGetter, block: BlockPos, random: RandomSource): Vec3? {
        if (!blocks.getBlockState(block).canOcclude()) return Vec3.atCenterOf(block)
        val open = Direction.entries.filterNot { blocks.getBlockState(block.relative(it)).canOcclude() }
        if (open.isEmpty()) return null
        val face = open[random.nextInt(open.size)].unitVec3i
        fun along(outward: Int) = if (outward != 0) outward * OFF_THE_FACE else (random.nextDouble() - HALF) * ACROSS_A_FACE
        return Vec3.atCenterOf(block).add(along(face.x), along(face.y), along(face.z))
    }

    /** The sharp end of a rod, which is where it points rather than where it sits. */
    private fun pointOf(blocks: BlockGetter, rod: BlockPos): Vec3 {
        val facing = blocks.getBlockState(rod).getValue(BlockStateProperties.FACING)
        return Vec3.atCenterOf(rod).add(Vec3.atLowerCornerOf(facing.unitVec3i).scale(HALF))
    }

    /**
     * Whatever is against the metal — **block by block, not by the shape's bounding box**.
     *
     * A fence is rarely a cuboid, and the box around an L covers the whole yard inside the corner: read
     * off the box, a copper wall round a field would have bitten everything standing in the field.
     */
    private fun touching(ground: Ground, run: Arcs.Run): Set<LivingEntity> {
        val near = ground.entitiesIn(around(run).inflate(AN_ARC)) { it is LivingEntity }
        return near.filterIsInstanceTo(LinkedHashSet<LivingEntity>()).filterTo(LinkedHashSet()) { entity ->
            val box = ground.boxOf(entity)
            run.blocks.any { box.intersects(AABB(it).inflate(AN_ARC)) }
        }
    }

    /**
     * And whatever the mast reaches, **measured from the tip** — a ball round it rather than a box, so a
     * stack of rods reads as one thing throwing rather than as a cube nobody can see the edges of — and
     * sees from the top of it, past nothing solid.
     */
    private fun thrownAt(level: ServerLevel, ground: Ground, rods: Set<BlockPos>): Set<LivingEntity> {
        val throws = Arcs.reachOfAMast(rods.size)
        if (throws <= NONE) return emptySet()
        val top = rods.maxBy { ground.toTheWorld(Vec3.atCenterOf(it)).y }
        val tip = ground.toTheWorld(Vec3.atCenterOf(top))
        val seesFrom = ground.toTheWorld(Vec3.atCenterOf(top).add(0.0, ABOVE_THE_TIP, 0.0))
        fun isInSight(entity: LivingEntity) = listOf(entity.eyePosition, entity.boundingBox.center).any { canSee(level, seesFrom, it) }
        val around = AABB.ofSize(tip, throws * 2, throws * 2, throws * 2)
        return level.getEntities(null as Entity?, around) { it is LivingEntity }
            .filterIsInstanceTo(LinkedHashSet<LivingEntity>())
            .filterTo(LinkedHashSet()) { it.position().distanceTo(tip) <= throws && isInSight(it) }
    }

    /** Whether nothing solid stands between [from] and [to], as vanilla's own line of sight asks. */
    private fun canSee(level: ServerLevel, from: Vec3, to: Vec3): Boolean {
        val hit = level.clip(ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()))
        return hit.type == HitResult.Type.MISS
    }

    /** What a bite costs the crystal feeding it: one charge, as every use pays. A pull or a push spends nothing. */
    private fun spendACharge(ground: Ground, run: Arcs.Run) = ground.spendACharge(Arcs.crystalsAround(ground.blocks, run.blocks))

    /**
     * A bolt coming down on a pile of arc crystal, which fills it (design §7.1.2).
     *
     * Called from `LightningBoltMixin` beside `Tempest.struck` — the one seam that fires once per bolt,
     * server side, with the trap's harmless flashes already filtered out.
     *
     * **A tempest Age charges the crystal and scours the copper in the same stroke**, vanilla's own
     * `clearCopperOnLightningStrike` doing the second half: the world that gives you the material is where
     * the machines run best, with no maintenance economy needing to be written.
     */
    fun struck(level: ServerLevel, at: BlockPos) {
        val pile = Arcs.pileConnectedTo(level, at)
        if (pile.isEmpty()) return
        val full = ArcCrystalBlock.fullCharge()
        for (block in pile) {
            val state = level.getBlockState(block)
            level.setBlockAndUpdate(block, state.setValue(ArcCrystalBlock.CHARGE, full))
        }
        val middle = pile.first()
        level.sendParticles(
            ARC_GREEN,
            middle.x + HALF,
            middle.y + HALF,
            middle.z + HALF,
            SPARKS_ON_A_STRIKE,
            SPARK_SPREAD,
            SPARK_SPREAD,
            SPARK_SPREAD,
            SPARK_SPEED,
        )
    }

    /**
     * How often a machine of this ratio bites, in ticks.
     *
     * **Any whole number of ticks, exactly**, which it was not while the machines only turned over every
     * fifth tick: an interval that was not a multiple of the beat landed on one far less often than it
     * said, and thirteen ticks fired every sixty-five — a machine five times weaker than its own number,
     * with nothing in a screenshot to say so. Applying the force every tick took the trap away rather than
     * working around it, so the rounding that used to be here is gone.
     *
     * Public and pure because it is the calibration surface: one crystal to one copper block is the anchor
     * the whole material is tuned against, and reading it off the mechanic is the only way a check stays
     * true when the mechanic is retuned ([Lures.reachFor] is public for the same reason).
     */
    fun bitesEvery(force: Double): Long =
        (ANCHOR_BITE_EVERY / force.coerceAtLeast(CLOSEST)).roundToLong().coerceIn(FASTEST_BITE, SLOWEST_BITE)

    /** And how hard, on the same ratio and against the same anchor. */
    fun bitesFor(force: Double): Float =
        (ANCHOR_BITE * force).coerceIn(LIGHTEST_BITE, HEAVIEST_BITE).toFloat()

    /**
     * The column a run throws into: **out of its far end, along its own heading, its own length**.
     *
     * One block across, which is the run's own cross-section — a line of metal projects a line of field.
     * Null for a run with no heading, which is copper; a mass has no axis to throw along and bites by
     * touch instead.
     */
    private fun beamOf(run: Arcs.Run): AABB? {
        val along = run.along ?: return null
        val mouth = run.blocks.last().relative(along)
        val far = run.blocks.last().relative(along, run.reach)
        return AABB(mouth).minmax(AABB(far))
    }

    private fun around(run: Arcs.Run): AABB =
        run.blocks.fold(AABB(run.blocks.first())) { box, block -> box.minmax(AABB(block)) }

    /**
     * Whether a field cannot move this.
     *
     * **Chainmail is the shield, and it is a mesh rather than a metaphor** (Jonah, 2026-09-09): a Faraday
     * cage is a conducting mesh, which is what chainmail is, and vanilla's one armour set with no crafting
     * recipe had nothing else to be for. It stops the *field* and not the bite — being inside a cage is no
     * help when you are touching the live thing yourself, which is also what keeps deretheni the answer to
     * a charged pile.
     *
     * Worn by anything, not only a player. A chainmail zombie walking unbothered through a grinder is the
     * kind of oddity worth keeping.
     */
    private fun isCaged(entity: Entity): Boolean =
        entity is LivingEntity && entity.getItemBySlot(EquipmentSlot.CHEST).`is`(Items.CHAINMAIL_CHESTPLATE)

    /**
     * Arc green at the operative end — **the far end of the run**, which is where a field is doing its
     * work and the only part of a build a player can watch.
     *
     * Drawn moving with the sense of the field, so a puller draws inward and a pusher outward and the two
     * are told apart without a tooltip.
     */
    private fun showTheBeam(level: ServerLevel, ground: Ground, run: Arcs.Run, sense: Double) {
        val along = alongOf(run, ground) ?: return
        val end = ground.toTheWorld(Vec3.atCenterOf(run.blocks.last()))
        // **Down the whole beam, so its reach is visible rather than inferred.** A field nobody can see
        // the end of is a field a builder has to discover by walking into it; this is the only thing that
        // says where it stops. Drifting with the sense, so a puller and a pusher are told apart by
        // watching rather than by remembering which metal is which.
        repeat(SPARKS_ALONG_A_BEAM) {
            val down = ONE_BLOCK_OUT + level.random.nextDouble() * run.reach
            val at = end.add(along.scale(down))
            val drift = along.scale(-sense * SPARK_DRIFT)
            level.sendParticles(ARC_GREEN, at.x, at.y, at.z, NONE_SO_IT_MOVES, drift.x, drift.y, drift.z, SPARK_SPEED)
        }
    }

    val ARC_CURRENT: ResourceKey<DamageType> =
        ResourceKey.create(Registries.DAMAGE_TYPE, "arc_current".location())

    /**
     * How far from a player a machine is looked for.
     *
     * A run may be [Arcs.LONGEST_RUN] long and reaches its own length past its end, so this is what it
     * takes for the furthest machine that could touch somebody to be found. **The first dial if a sky of
     * these ever costs anything**, since the section count goes as its cube.
     */
    private const val LOOKED_FOR_WITHIN = Arcs.LONGEST_RUN * 2.0

    /** How often the machines turn over. Fine enough to feel continuous, coarse enough to be cheap. */
    const val LOOKED_FOR_EVERY = 5L

    private const val CREDITED_WITHIN = 16.0

    /**
     * How hard a one-to-one array shoves at point blank, per turn.
     *
     * **Per tick now, not per beat**, and much harder than it was (Jonah, 2026-09-09: iron and gold felt
     * weak beside copper). About two thirds of gravity at one-to-one, against a sixth of it before once
     * the old falloff was averaged in — so an ordinary array is a drag you lean against and a well-fed
     * one carries you off. [MOST_FORCE] is what stops an absurd ratio firing anything into orbit, and at
     * that ceiling this is six times gravity, which is the catastrophic end the copper ladder also has.
     */
    private const val PULL_AT_ONE_TO_ONE = 0.05
    private const val MOST_FORCE = 12.0
    private const val TOWARD = 1.0
    private const val AWAY = -1.0

    /** What a one-to-one machine bites for and how often — half a heart a second, and the anchor. */
    private const val ANCHOR_BITE = 1.0
    private const val ANCHOR_BITE_EVERY = 20.0

    /**
     * And the ends of both ramps.
     *
     * [FASTEST_BITE] is ten ticks because that is vanilla's own invulnerability window: anything faster
     * would be swallowed rather than felt, and a machine whose extra crystal did nothing is worse than one
     * that stops improving.
     */
    private const val FASTEST_BITE = 10L
    private const val SLOWEST_BITE = 60L
    private const val LIGHTEST_BITE = 0.5
    private const val HEAVIEST_BITE = 12.0

    /** Brilliant electric green — the set's key colour, as violet is the meteors'. */
    internal val ARC_GREEN = DustParticleOptions(0x3C_FF_6A, 1.0f)

    /** How many sparks a beam shows a turn. Enough to read its length at a glance, no more. */
    private const val SPARKS_ALONG_A_BEAM = 2
    private const val ONE_BLOCK_OUT = 1.0

    /** How often one block of a live assembly twinkles. Sparse: a fence should not read as a light. */
    private const val A_BLOCK_SPARKS_ONE_TURN_IN = 22
    private const val ONE_SPARK = 1

    /** How far from a block's middle a spark on its face sits, just clear of it, and how much of the face it may land on. */
    private const val OFF_THE_FACE = 0.55
    private const val ACROSS_A_FACE = 0.8
    private const val AT_THE_POINT = 0.08
    private const val SPARKS_AT_A_TIME = 2

    /** And what a bolt landing on a pile throws, which should be seen from wherever you were sheltering. */
    private const val SPARKS_ON_A_STRIKE = 60
    private const val SPARK_DRIFT = 0.6

    /** Vanilla's flag for "these three numbers are a velocity", which is a count of nought. */
    private const val NONE_SO_IT_MOVES = 0
    private const val SPARK_SPREAD = 0.25
    private const val SPARK_SPEED = 0.02

    /** How far past the copper a bare mass is still touching you. */
    private const val AN_ARC = 0.35

    private const val CLOSEST = 0.001
    private const val NONE = 0.0
    private const val HALF = 0.5

    /** Where a mast sees from: just over the top of its highest rod, out of the rod's own shape. */
    private const val ABOVE_THE_TIP = 0.51
}
