package co.voik.agesandtheart.generation

import co.voik.agesandtheart.AgeConfig
import co.voik.agesandtheart.Constants
import co.voik.agesandtheart.age.AgeRecipe
import co.voik.agesandtheart.age.AgeSavedData
import co.voik.agesandtheart.age.aspect.Atmosphere
import co.voik.agesandtheart.age.aspect.Terrain
import co.voik.agesandtheart.age.cataclysm.Cataclysms
import co.voik.agesandtheart.age.consequence.Consequence
import co.voik.agesandtheart.book.DescriptiveBookRecipe
import co.voik.agesandtheart.worldgen.feature.LandformTerritories
import co.voik.agesandtheart.worldgen.ruins.CavernRuins
import co.voik.ephemeris.RuntimeLevelConfig
import co.voik.ephemeris.RuntimeLevelEvents
import co.voik.ephemeris.RuntimeLevels
import co.voik.ephemeris.sky.LevelAppearance
import java.util.WeakHashMap
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.SectionPos
import net.minecraft.core.registries.Registries
import net.minecraft.nbt.NbtAccounter
import net.minecraft.nbt.NbtIo
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.tags.BlockTags
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.NoiseColumn
import net.minecraft.world.level.block.BaseFireBlock
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.LeavesBlock
import net.minecraft.world.level.dimension.end.EnderDragonFight
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.level.levelgen.structure.BoundingBox
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.level.storage.LevelResource

/**
 * Loader-agnostic lifecycle for Ages. Opening and discarding a level is Ephemeris' [RuntimeLevels]; this
 * layer owns the bookkeeping, which recipe and dimension type a level is opened with, and the
 * persistence-replay policy.
 *
 * Ephemeris does not restore levels on restart, so Age ids are tracked in [AgeSavedData] and re-opened via
 * [reloadSaved] from each loader's "server started" event.
 */
object Ages {
    /**
     * Settle every Age's air as it opens, however it came to be open.
     *
     * On the library's own event rather than at each call site: writing an Age, linking to one and replaying
     * the saved list on boot all end in the same place, and the replay used to be the one that missed.
     */
    fun attach() {
        RuntimeLevelEvents.whenOpened(::settleTheAir)
        RuntimeLevelEvents.whenOpened(::lendTheDragon)
    }

    /**
     * The recipe [level] was written from, or null where it is no Age of ours.
     *
     * The namespace test comes first because this is asked of every level, lightning bolt and open
     * instrument, and a level outside our namespace should cost one string comparison.
     */
    fun recipeOf(level: ServerLevel): AgeRecipe? {
        val id = level.dimension().identifier()
        if (id.namespace != Constants.MOD_ID) return null
        return AgeSavedData.get(level.server).recipe(id)
    }

    /**
     * **The dragon belonging to the world the book was written over**, for an Age wearing a type of ours.
     *
     * `ServerLevel` makes the fight in its own constructor when its dimension type asks for one, so an Age
     * that kept the End's rock has it already and this leaves that one alone. An Age that *named a
     * landform* wears one of ours instead, and ours cannot ask: the flag would double a set of three, and
     * a dragon is a fact about the world rather than about the height band the type exists to declare. So
     * it is lent on opening, exactly as the air is (§4, and the same reading as the roof and the skylight).
     *
     * `setDragonFight` carries `@VisibleForTesting` and is still the right seam. The alternatives are a
     * Mixin into a constructor to set one field, or a fourth and fifth dimension type; a public method
     * vanilla already maintains beats both.
     */
    private fun lendTheDragon(level: ServerLevel) {
        // Vanilla made one already, and a second would race the first over the same saved data.
        if (level.dimensionType().hasEnderDragonFight()) return
        val recipe = recipeOf(level) ?: return
        val worldItWasWrittenOver = level.registryAccess().lookupOrThrow(Registries.DIMENSION_TYPE)
            .getOrThrow(recipe.template.dimensionType).value()
        if (!worldItWasWrittenOver.hasEnderDragonFight()) return

        val fight = level.dataStorage.computeIfAbsent(EnderDragonFight.TYPE)
        fight.init(level, level.seed, BlockPos.ZERO)
        @Suppress("DEPRECATION")
        level.setDragonFight(fight)
    }

    /**
     * Creates a brand-new Age and records it for persistence. Null if a level of that id is already loaded,
     * or the id is held for an Age still to be renamed to it — which is how a book bound to such an Age
     * opens nothing until it arrives, rather than a second world of the same name.
     */
    fun create(server: MinecraftServer, id: Identifier, recipe: AgeRecipe): ServerLevel? {
        val dimensionKey = ResourceKey.create(Registries.DIMENSION, id)
        if (server.getLevel(dimensionKey) != null) return null // already loaded
        if (AgeSavedData.get(server).isReserved(id)) return null
        // Record the recipe *before* opening: [open] builds the world from what is recorded.
        AgeSavedData.get(server).add(id, recipe)
        val level = open(server, id)
        // Searched for now, as the Age is written, rather than holding up the first link into it.
        if (recipe.composition?.linkIn != null) arrivalIn(level)
        Constants.LOG.info("Created Age {} [{}]", id, recipe)
        return level
    }

    /**
     * Opens the Age [id] from its recorded recipe, or returns it if it is open already. Opening an existing
     * Age reuses its saved chunks. Used for travel and restart-replay; must be called on the server thread.
     * An [id] with no recorded recipe opens as a book that says nothing would ([DescriptiveBookRecipe.sayingNothing]).
     */
    fun open(server: MinecraftServer, id: Identifier): ServerLevel {
        val recipe = AgeSavedData.get(server).recipe(id) ?: DescriptiveBookRecipe.sayingNothing(server, id)
        return RuntimeLevels.open(
            server,
            id,
            RuntimeLevelConfig(
                dimensionType = server.registryAccess()
                    .lookupOrThrow(Registries.DIMENSION_TYPE)
                    .getOrThrow(ResourceKey.create(Registries.DIMENSION_TYPE, AgeGeneration.dimensionType(recipe))),
                generator = AgeGeneration.chunkGenerator(server, recipe),
                seed = recipe.seed,
                customSpawners = AgeGeneration.spawnersFor(server, recipe),
                horizonAtTheFloor = AgeGeneration.hasNothingBeneathIt(recipe),
                clock = AgeGeneration.clockFor(recipe),
            ),
        )
    }

    /**
     * Files [recipe] as [id]'s and tells the running Age, so its generation and its look stop answering from
     * the recipe it opened with. Without the second half a rewritten recipe reaches every report and no chunk.
     */
    fun retell(server: MinecraftServer, id: Identifier, recipe: AgeRecipe) {
        AgeSavedData.get(server).add(id, recipe)
        val level = open(server, id)
        (level.chunkSource.generator as? AgeChunkGenerator)?.rewriteConsequence(Consequence.of(server, recipe))
        Skies.describe(level)
    }

    /**
     * The Age's own layer over the environment vanilla built for the level.
     *
     * **On opening rather than in the generator**, because an attribute is a fact about the *level* and
     * nothing in generation reads one — and on every open rather than once, because a level is built afresh
     * from the recipe each time the server starts.
     */
    private fun settleTheAir(level: ServerLevel) {
        val recipe = recipeOf(level) ?: return
        val composition = recipe.composition ?: return
        Atmosphere.settle(level, recipe.seed, composition, recipe.template)
    }

    /**
     * An id for a new Age, taken from what its writer [called] it where that can be made into one.
     *
     * A dimension id may only hold `[a-z0-9/._-]`, so a name is folded to that and numbered if it is
     * already taken. Anything left with nothing usable — punctuation, another script — falls back to the
     * counter. The id is also the seed source, so two Ages of the same name still differ.
     */
    fun allocateId(server: MinecraftServer, called: String = ""): Identifier =
        idCalled(server, called)
            ?: Identifier.fromNamespaceAndPath(Constants.MOD_ID, "age_${AgeSavedData.get(server).allocateIndex()}")

    /** A free id taken from what an Age is [called], or null where nothing usable is left of the name. */
    fun idCalled(server: MinecraftServer, called: String): Identifier? {
        val data = AgeSavedData.get(server)
        val stem = folded(called)
        if (stem.isEmpty()) return null
        for (attempt in 1..NAME_ATTEMPTS) {
            val path = if (attempt == 1) stem else "${stem}_$attempt"
            val candidate = Identifier.fromNamespaceAndPath(Constants.MOD_ID, path)
            val isFree = candidate !in data.ages && !data.isReserved(candidate)
            if (isFree) return candidate
        }
        return null
    }

    private fun folded(name: String): String =
        name.lowercase()
            .map { if (it in 'a'..'z' || it in '0'..'9') it else '_' }
            .joinToString("")
            .split('_')
            .filter { it.isNotEmpty() }
            .joinToString("_")
            .take(MAX_NAME_LENGTH)
            .trim('_')

    /**
     * The Age [id], written from [recipe] if it does not exist yet. Null if it could not be written.
     * An Age that already exists keeps the recipe it was written from — [recipe] says what to write,
     * not what to become.
     */
    fun ensure(server: MinecraftServer, id: Identifier, recipe: AgeRecipe): ServerLevel? =
        if (id in AgeSavedData.get(server).ages) open(server, id) else create(server, id, recipe)

    /**
     * Puts a player down on solid ground in an Age.
     *
     * A per-dimension spawn point cannot be set afterwards — a runtime level is given `DerivedLevelData`,
     * whose `setSpawn` does nothing — so footing is searched for outward from the origin instead.
     */
    fun teleport(player: ServerPlayer, level: ServerLevel) {
        // Nothing under eager delivery, which is what we run: the player already knows every Age. It marks
        // the route all the same, so going lazy is one call to `LevelAppearance.lazily` and no hunting for
        // the places a player starts travelling.
        LevelAppearance.expecting(player, level.dimension())
        val predicted = arrivals.getOrPut(level) { workOutTheArrivalIn(level) }
        // **Settled now only where the ground is already whole.** Reading it otherwise builds the chunk on this
        // thread — seconds on a cold Age, with every player on the server stopped and the visitor looking at
        // the world they were leaving. The visitor goes at once instead, into vanilla's loading screen, which
        // waits on the chunk as a portal's does, and is moved onto their footing the tick it is whole.
        val arrival = if (isWhole(level, predicted)) {
            settled(level, predicted).also { arrivals[level] = it }
        } else {
            waitingToOpen += WaitingArrival(level, predicted, player)
            predicted
        }
        putDown(player, level, arrival)
    }

    private fun putDown(player: ServerPlayer, level: ServerLevel, arrival: Arrival) {
        // `teleportTo` gained a relative-movement set and a "set camera" flag. Nothing here is relative and
        // the camera should follow, which is the empty set and `true`.
        player.teleportTo(
            level, arrival.at.x + 0.5, arrival.at.y.toDouble(), arrival.at.z + 0.5,
            emptySet(), arrival.facing?.toYRot() ?: player.yRot, player.xRot, true,
        )
    }

    /** An arrival a visitor was sent to before its chunk was whole, still to be settled. */
    private class WaitingArrival(val level: ServerLevel, val arrival: Arrival, val visitor: ServerPlayer, var ticksWaited: Int = 0)

    private val waitingToOpen = mutableListOf<WaitingArrival>()

    /**
     * Settles every waiting arrival whose chunk has become whole, and moves its visitor onto the footing found, where
     * they are still standing where they were put. One whose visitor left before it was is given up after a while,
     * since nothing then holds the chunk loaded.
     */
    fun openUpWaitingArrivals() {
        if (waitingToOpen.isEmpty()) return
        waitingToOpen.removeAll { waiting ->
            waiting.ticksWaited++
            val whole = isWhole(waiting.level, waiting.arrival)
            if (whole) {
                val arrival = settled(waiting.level, waiting.arrival).also { arrivals[waiting.level] = it }
                val visitor = waiting.visitor
                val stillWherePut = visitor.level() == waiting.level &&
                    visitor.blockPosition().closerThan(waiting.arrival.at, STILL_WHERE_PUT)
                if (arrival != waiting.arrival && stillWherePut) putDown(visitor, waiting.level, arrival)
            }
            whole || waiting.ticksWaited > MOST_TICKS_AN_ARRIVAL_WAITS
        }
    }

    /** How far a waiting visitor may have moved and still be moved onto the footing found. */
    private const val STILL_WHERE_PUT = 3.0

    /** An integrated server stopping: the next world has none of these levels. */
    fun serverStopped() = waitingToOpen.clear()

    private fun isWhole(level: ServerLevel, arrival: Arrival): Boolean =
        level.chunkSource.getChunkNow(SectionPos.blockToSectionCoord(arrival.at.x), SectionPos.blockToSectionCoord(arrival.at.z)) != null

    /** A minute: a cold Age's arrival takes seconds, and one still not whole after this has nobody waiting on it. */
    private const val MOST_TICKS_AN_ARRIVAL_WAITS = 20 * 60

    /**
     * Where a visitor lands and which way they face. [facing] is null for footing found in the rock, where
     * a visitor keeps the heading they had; set, it marks a built doorway that [settled] must not widen. [inside] is
     * the piece of a structure the visitor is to stand in, where they are.
     */
    data class Arrival(val at: BlockPos, val facing: Direction? = null, val inside: BoundingBox? = null)

    /**
     * Where a visitor lands — the block their feet occupy.
     *
     * **Shared with the linking panel** (§7.8.1) so that what a book shows and where it puts you cannot be
     * two different places. Loads the chunk it answers about, since neither caller can use a height read
     * off ungenerated ground.
     */
    fun arrivalIn(level: ServerLevel): BlockPos = arrivals.getOrPut(level) { workOutTheArrivalIn(level) }.at

    /**
     * Where each Age's arrival is, worked out once per level.
     *
     * **Because working it out is the slowest thing a first link does.** [findFooting] samples columns of
     * `getBaseHeight`, each a full run of the generator's density functions, and both linking and the
     * linking panel ask. Measured on a cold Age before it was memoised: 16,269ms to find the arrival
     * against 122ms to roll and open the whole world.
     *
     * A generator is rebuilt identically on every open, so the second answer would always be the first —
     * except that `AgeConfig.searchForSolidGround` can change between server runs, which is why this is a
     * memo rather than anything persisted. Weakly keyed on the level, so an arrival lasts exactly as long
     * as the level it was worked out for: an Age deleted and written again, or one of the same name in
     * another world, is a different level and works out its own.
     */
    private val arrivals = WeakHashMap<ServerLevel, Arrival>()

    /**
     * At what the book's `arrival` named where it was found, else into the D'ni city where the Age has one (design
     * §7.6), else where the landform asks, and otherwise onto footing near the origin.
     */
    private fun workOutTheArrivalIn(level: ServerLevel): Arrival {
        linkedInArrivalIn(level)?.let { return it }
        CavernRuins.arrivalIn(level)?.let { return it }
        landformArrivalIn(level)?.let { return it }
        val (landingX, landingZ) = findFooting(level)
        return Arrival(footingIn(level, landingX, landingZ))
    }

    /** On the column the Age's landform asks a link to arrive on: the summit of the hollow tree nearest the origin. */
    private fun landformArrivalIn(level: ServerLevel): Arrival? {
        val column = (level.chunkSource.generator as? AgeChunkGenerator)?.landformArrival ?: return null
        return Arrival(footingIn(level, column.x(), column.z()))
    }

    /**
     * Where the book's `arrival` arrives, searched for once and kept with the Age, or null where it named nothing or
     * nothing of it is near.
     */
    private fun linkedInArrivalIn(level: ServerLevel): Arrival? {
        val recipe = recipeOf(level) ?: return null
        val anchor = recipe.composition?.linkIn ?: return null
        val id = level.dimension().identifier()
        val saved = AgeSavedData.get(level.server)
        if (!saved.hasSearchedForLinkIn(id)) saved.rememberLinkIn(id, LinkingIn.arrivalAt(level, recipe, anchor))
        return saved.linkInOf(id)?.let { Arrival(it, inside = LinkingIn.insideAt(level, anchor, it)) }
    }

    /**
     * Where a visitor stands in one column: the space above the highest thing that will hold them.
     *
     * **Asked of the generator, never of the world.** Reading a heightmap means the chunk exists, and
     * generating one to full costs seconds on a cold Age — eight and a half of them, measured, against
     * seventeen milliseconds for the search that chose the column. It also blocks the server thread, so
     * nothing else could start until it finished. The generator answers the same question about the same
     * terrain without a chunk, and the chunk gets generated anyway a moment later as the ring's own centre.
     *
     * What is given up is decoration: this is the shape of the rock, so a visitor may arrive inside a tree
     * that grew there. [settled] finds the footing near it in the world as it stands.
     *
     * Three answers, because a column need not have a floor in it. Ordinarily the top of the surface, or
     * the first floor under the roof in a world shut overhead. Where the column holds nothing at all — an
     * Age of open sky or the void — the waterline, or ground level where that is the floor, so a visitor arrives in the
     * air rather than on the world's floor ([settled] lays a platform under them in the void).
     * Where it is solid to the top, the highest a player fits.
     */
    internal fun footingIn(level: ServerLevel, x: Int, z: Int): BlockPos {
        val generator = level.chunkSource.generator
        val randomState = level.chunkSource.randomState()
        val topOfTheColumn = if (level.dimensionType().hasCeiling()) {
            floorUnderTheRoof(generator.getBaseColumn(x, z, level, randomState), level)
        } else {
            generator.getBaseHeight(x, z, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, level, randomState) - 1
        }
        val standing = when {
            topOfTheColumn < level.minY -> openAirArrivalIn(level)
            topOfTheColumn + 1 + HEADROOM > level.maxY -> level.maxY - HEADROOM
            else -> topOfTheColumn + 1
        }
        return BlockPos(x, standing, z)
    }

    /** The waterline, or vanilla's ground level where the waterline is the world's floor, as in the void. */
    private fun openAirArrivalIn(level: ServerLevel): Int =
        if (level.seaLevel > level.minY + HEADROOM) level.seaLevel else VANILLAS_GROUND_LEVEL

    private const val VANILLAS_GROUND_LEVEL = 64

    /**
     * Where a visitor sent to [arrival] stands, read off the world now that its chunk is whole. The arrival was predicted from the bare rock, before trees, snow, boulders and structures stood on it, so
     * the visitor stands on the first footing near it: in the predicted column or one beside it, at the predicted
     * height or up to [SEARCH_UP] above it, then a little below it, nearest the predicted height first, so a visitor
     * meets the ground beside a tree rather than its crown. Only where there is none is room carved.
     *
     * A built doorway keeps its place and is opened in its own column; over the void a platform is laid.
     */
    internal fun settled(level: ServerLevel, arrival: Arrival): Arrival {
        val (at, facing, inside) = arrival
        if (facing == null && isOverTheVoid(level, at) && hasNothingUnder(level, at)) {
            layPlatformUnder(level, at)
            return arrival
        }
        if (facing != null) {
            openUp(level, at, reach = 0)
            return arrival
        }
        fun isLoaded(spot: BlockPos) =
            level.chunkSource.getChunkNow(SectionPos.blockToSectionCoord(spot.x), SectionPos.blockToSectionCoord(spot.z)) != null
        inside?.let { floorIn(level, it, at, ::isLoaded) }?.let { return Arrival(it) }
        return footingNear(level, at, ::isLoaded)?.let { Arrival(it) } ?: arrival.also { openUp(level, at, reach = 1) }
    }

    /** The nearest place near [at] a visitor fits standing on something, or null where there is none in loaded ground. */
    internal fun footingNear(level: BlockGetter, at: BlockPos, isLoaded: (BlockPos) -> Boolean): BlockPos? {
        val heights = (0..SEARCH_UP) + (1..SEARCH_DOWN).map { -it }
        val columns = (-SEARCH_ACROSS..SEARCH_ACROSS).flatMap { dx -> (-SEARCH_ACROSS..SEARCH_ACROSS).map { dz -> dx to dz } }
            .sortedBy { (dx, dz) -> dx * dx + dz * dz }
        for (dy in heights) {
            for ((dx, dz) in columns) {
                val spot = at.offset(dx, dy, dz)
                if (isLoaded(spot) && fitsAt(level, spot)) return spot
            }
        }
        return null
    }

    /** The floor in [piece] nearest [at] with some of the piece over it, dry before drowned, or null where it is all open to the sky. */
    private fun floorIn(level: BlockGetter, piece: BoundingBox, at: BlockPos, isLoaded: (BlockPos) -> Boolean): BlockPos? {
        fun isCovered(spot: BlockPos) = (spot.y + 2..piece.maxY()).any { !level.getBlockState(spot.atY(it)).getCollisionShape(level, spot.atY(it)).isEmpty }
        val across = maxOf(piece.minX(), at.x - INSIDE_REACH)..minOf(piece.maxX(), at.x + INSIDE_REACH)
        val along = maxOf(piece.minZ(), at.z - INSIDE_REACH)..minOf(piece.maxZ(), at.z + INSIDE_REACH)
        val floors = across.flatMap { x -> along.flatMap { z -> (piece.minY()..piece.maxY()).map { y -> BlockPos(x, y, z) } } }
            .filter { isLoaded(it) && fitsAt(level, it) && isCovered(it) }
        val dry = floors.filter { level.getFluidState(it).isEmpty }
        return dry.ifEmpty { floors }.minByOrNull { it.distSqr(at) }
    }

    /** Whether a visitor fits with their feet at [feet]: nothing they would collide with, and a floor that holds them or water to swim in. */
    private fun fitsAt(level: BlockGetter, feet: BlockPos): Boolean {
        if (feet.y <= level.minY || feet.y + 1 > level.maxY) return false
        val below = feet.below()
        val floor = level.getBlockState(below)
        val isLeaves = floor.block is LeavesBlock || floor.`is`(BlockTags.LEAVES)
        val holdsThemUp = floor.isFaceSturdy(level, below, Direction.UP) && !isLeaves
        val swims = floor.fluidState.type.isSame(Fluids.WATER)
        return isRoomAt(level, feet) && isRoomAt(level, feet.above()) && (holdsThemUp || swims)
    }

    /** Whether nothing at [at] would hold a visitor or hurt them: no collision, no lava, no fire, no powder snow. */
    private fun isRoomAt(level: BlockGetter, at: BlockPos): Boolean {
        val state = level.getBlockState(at)
        val hurts = state.fluidState.type.isSame(Fluids.LAVA) || state.block is BaseFireBlock || state.`is`(Blocks.POWDER_SNOW)
        return !hurts && state.getCollisionShape(level, at).isEmpty
    }

    /**
     * Clears room at [at], [reach] blocks each way, for a level with no footing near it — an Age linked into deep in
     * rock, or the overworld's spawn under a heap of rubble fallen out of one. Only what a visitor would collide with
     * goes, so the grass and flowers around them stay; and a floor is laid under the pocket where it has none, or one
     * carved out of a hillside drops the visitor through it.
     *
     * Only on the way in, never on the way to a panel: a book that carved a pocket merely by being opened would edit
     * an Age nobody had visited.
     */
    private fun openUp(level: ServerLevel, at: BlockPos, reach: Int) {
        val cursor = BlockPos.MutableBlockPos()
        fun collides(x: Int, y: Int, z: Int) = !isRoomAt(level, cursor.set(x, y, z))
        if (!collides(at.x, at.y, at.z) && !collides(at.x, at.y + 1, at.z) && level.getBlockState(at.below()).isFaceSturdy(level, at.below(), Direction.UP)) return
        Constants.LOG.info("Carving room to arrive at {} in {}", at, level.dimension().identifier())
        for (y in at.y..at.y + HEADROOM) {
            for (x in at.x - reach..at.x + reach) {
                for (z in at.z - reach..at.z + reach) {
                    if (collides(x, y, z)) level.setBlockAndUpdate(cursor.set(x, y, z), Blocks.AIR.defaultBlockState())
                }
            }
        }
        for (x in at.x - reach..at.x + reach) {
            for (z in at.z - reach..at.z + reach) {
                val under = cursor.set(x, at.y - 1, z)
                if (!level.getBlockState(under).isFaceSturdy(level, under, Direction.UP)) level.setBlockAndUpdate(under, FOOTING_BLOCK)
            }
        }
    }

    /** How far above the predicted footing, across and below, a visitor's footing is looked for before room is carved. */
    private const val SEARCH_UP = 24

    /** How far across a structure's piece a floor to arrive on is looked for. */
    private const val INSIDE_REACH = 16
    private const val SEARCH_ACROSS = 4
    private const val SEARCH_DOWN = 6

    /**
     * Whether [at] stands in a territory of the void landform. Only there is a platform laid: anywhere else, seeing
     * through the linking panel whether there is somewhere to land is the visitor's to do.
     */
    private fun isOverTheVoid(level: ServerLevel, at: BlockPos): Boolean =
        recipeOf(level)?.let { landformAt(level, it, at.x, at.z) } == Terrain.VOID

    /** The landform a column of [recipe]'s Age stands in, as its generator divides them, or null for an Age made of none. */
    internal fun landformAt(level: ServerLevel, recipe: AgeRecipe, x: Int, z: Int): Terrain? {
        val terrains = recipe.composition?.terrains ?: return null
        if (terrains.size == 1) return terrains.single()
        val territories = level.chunkSource.generator as? LandformTerritories ?: return null
        return terrains.getOrNull(territories.territoryAt(x, z))
    }

    /** Whether the column under [at] is open air all the way down, so a visitor arriving there would fall for ever. */
    private fun hasNothingUnder(level: ServerLevel, at: BlockPos): Boolean {
        val cursor = BlockPos.MutableBlockPos()
        return (level.minY..<at.y).all { y -> level.getBlockState(cursor.set(at.x, y, at.z)).isAir }
    }

    /**
     * A small platform under [at], for an arrival over the void. Stands in for a linking chamber until a book can
     * write one.
     */
    private fun layPlatformUnder(level: ServerLevel, at: BlockPos) {
        Constants.LOG.info("Laying a platform to arrive on at {} in {}", at, level.dimension().identifier())
        val cursor = BlockPos.MutableBlockPos()
        for (x in at.x - PLATFORM_REACH..at.x + PLATFORM_REACH) {
            for (z in at.z - PLATFORM_REACH..at.z + PLATFORM_REACH) {
                if (level.getBlockState(cursor.set(x, at.y - 1, z)).isAir) level.setBlockAndUpdate(cursor, PLATFORM_BLOCK)
            }
        }
    }

    /** How far the platform reaches each way from the arrival: five blocks across. */
    private const val PLATFORM_REACH = 2

    private val PLATFORM_BLOCK get() = Blocks.STONE.defaultBlockState()

    /** What a carved arrival stands on, where there was nothing. */
    private val FOOTING_BLOCK get() = Blocks.STONE.defaultBlockState()

    /**
     * The floor of a world that is **shut overhead**, found by walking down past the roof.
     *
     * A surface heightmap answers the *roof* in such a world, so asking one put a player on top of an
     * infernal Age looking at the sky (Jonah, 2026-08-14, walked). Vanilla has the same problem in the
     * nether and answers it the same way: come down from the ceiling and take the first floor with room
     * to stand on it.
     *
     * The column is read rather than the heightmap because a heightmap has no notion of "the second solid
     * thing down", which is the whole of what is wanted here.
     */
    private fun floorUnderTheRoof(column: NoiseColumn, level: ServerLevel): Int {
        fun isAirAt(y: Int) = column.getBlock(y).isAir
        // A sea of lava is no floor, though it fills the column as one would.
        fun holdsThemAt(y: Int) = !isAirAt(y) && column.getBlock(y).fluidState.isEmpty
        fun standingRoomAt(y: Int) = holdsThemAt(y) && isAirAt(y + 1) && isAirAt(y + 2)

        var y = level.maxY - HEADROOM
        // Down through whatever air is above the roof, then through the roof itself.
        while (y > level.minY && isAirAt(y)) y--
        while (y > level.minY && !isAirAt(y)) y--
        while (y > level.minY) {
            if (standingRoomAt(y)) return y
            y--
        }
        // A column with no floor under its roof at all, which the caller reads as holding nothing.
        return level.minY - 1
    }

    /** Room for a player above the floor they are put on, which is what makes a floor one. */
    private const val HEADROOM = 2

    /**
     * A column standing clear of the sea, or failing that the shallowest one found.
     *
     * Asks the generator rather than the world, so no chunk is generated until one is chosen — which is
     * what makes a wide search affordable at all. Answering with the shallowest column rather than the
     * origin costs nothing, since its height was sampled on the way past.
     */
    private fun findFooting(level: ServerLevel): Pair<Int, Int> {
        if (!AgeConfig.searchForSolidGround.get()) return ORIGIN

        val generator = level.chunkSource.generator
        val randomState = level.chunkSource.randomState()
        val waterline = generator.seaLevel
        fun heightAt(column: Pair<Int, Int>) =
            generator.getBaseHeight(column.first, column.second, Heightmap.Types.WORLD_SURFACE_WG, level, randomState)

        var shallowest = ORIGIN
        var shallowestHeight = Int.MIN_VALUE
        for (column in candidateColumns()) {
            val height = heightAt(column)
            if (height > waterline) return column
            if (height > shallowestHeight) {
                shallowestHeight = height
                shallowest = column
            }
        }
        return shallowest
    }

    /**
     * Every column worth trying, the widely spaced ones first.
     *
     * Every candidate is a full run of the generator's density functions, so how many there are and what
     * order they come in is the whole of the cost. Widely across the whole reach, closely only near home:
     * the wide lattice finds any landmass broader than its own step wherever it is, and the close one adds
     * precision about small ground, which is only worth crossing a world for if it is nearby.
     */
    internal fun candidateColumns(): Sequence<Pair<Int, Int>> = sequence {
        yieldAll(outwardFromOrigin(WIDE_STEP, FOOTING_REACH))
        yieldAll(outwardFromOrigin(FOOTING_STEP, CLOSE_REACH))
    }.distinct()

    /** Lattice of candidate columns at [step], nearest ring first, out to [reach]. */
    private fun outwardFromOrigin(step: Int, reach: Int): Sequence<Pair<Int, Int>> = sequence {
        yield(ORIGIN)
        for (ring in 1..reach / step) {
            val extent = ring * step
            for (along in -extent..extent step step) {
                yield(along to -extent)
                yield(along to extent)
                yield(-extent to along)
                yield(extent to along)
            }
        }
    }

    private val ORIGIN = 0 to 0

    // A step under a chunk, out far enough to clear the widest island spacing we place.
    private const val FOOTING_STEP = 12

    /** Four chunks, and a multiple of [FOOTING_STEP] so its lattice is a subset of the close one. */
    private const val WIDE_STEP = 48

    /** How far the wide lattice reaches, which is how far an Age is searched at all. */
    private const val FOOTING_REACH = 288

    /** How far the close lattice reaches, past which small ground is not worth the columns to find. */
    private const val CLOSE_REACH = 72

    /** How many numbered variants of a name to try before falling back to the counter. */
    private const val NAME_ATTEMPTS = 64
    private const val MAX_NAME_LENGTH = 48

    /**
     * Discards an Age: its dimension and its saved chunks both go. Returns whether it existed and was
     * removed. Anyone standing in it is [evict]ed first.
     */
    fun delete(server: MinecraftServer, id: Identifier): Boolean {
        val saved = AgeSavedData.get(server)
        if (id !in saved.ages) return false
        evict(server, id)
        deletionListeners.forEach { it(server, id) }
        if (!RuntimeLevels.delete(server, id)) return false
        saved.remove(id)
        LevelAppearance.forget(ResourceKey.create(Registries.DIMENSION, id))
        Constants.LOG.info("Deleted Age {}", id)
        return true
    }

    /**
     * Moves the Age [from] to the id [to], chunks and all, and opens it there. Returns whether it moved; where
     * it did not, the Age is open at [from] as before.
     *
     * For an Age whose id was a placeholder — a crystal viewer's preview, made before its book had a title
     * ([co.voik.agesandtheart.desk.PreviewedAges]). Refused where anyone is standing in it, since closing a
     * level under a player is not something a rename should do, or where [to] is taken.
     */
    fun rename(server: MinecraftServer, from: Identifier, to: Identifier): Boolean {
        val saved = AgeSavedData.get(server)
        if (from !in saved.ages || to in saved.ages) return false
        val leaving = ResourceKey.create(Registries.DIMENSION, from)
        if (server.getLevel(leaving)?.players()?.isNotEmpty() == true) return false
        if (!RuntimeLevels.move(server, from, to)) {
            // Closed and not moved, or not closed at all: either way it is still at its old id.
            open(server, from)
            return false
        }
        saved.rename(from, to)
        LevelAppearance.forget(leaving)
        open(server, to)
        Constants.LOG.info("Renamed Age {} to {}", from, to)
        return true
    }

    /**
     * Holds [to] for the Age [from] and renames it when [renameIfOwed] is next asked of it — or at the next
     * boot, before anything opens. For an Age that cannot be closed yet because its ring is generating.
     */
    fun renameLater(server: MinecraftServer, from: Identifier, to: Identifier) {
        AgeSavedData.get(server).renameLater(from, to)
        Constants.LOG.info("Age {} will be renamed to {} once it is warmed", from, to)
    }

    /** Renames [from] if a rename is owed to it. The rename stays owed, to be tried at boot, if it fails. */
    fun renameIfOwed(server: MinecraftServer, from: Identifier) {
        val to = AgeSavedData.get(server).pendingRenames[from] ?: return
        if (!rename(server, from, to)) Constants.LOG.warn("Could not rename {} to {} yet; it will be tried again at boot", from, to)
    }

    /**
     * Tells [listener] the id of every Age [delete] discards, before its level closes — including an Age
     * whose level was never opened, which Ephemeris' `RuntimeLevelEvents.whenClosing` does not report.
     */
    fun whenDeleted(listener: (MinecraftServer, Identifier) -> Unit) {
        deletionListeners.add(listener)
    }

    private val deletionListeners = mutableListOf<(MinecraftServer, Identifier) -> Unit>()

    /** Discards every Age, returning how many went. */
    fun deleteAll(server: MinecraftServer): Int =
        // Copied first: deleting mutates the set we would otherwise be iterating.
        AgeSavedData.get(server).ages.toList().count { delete(server, it) }

    /** Sends anyone inside an Age back to the overworld spawn, so nothing is left in a dead dimension. */
    private fun evict(server: MinecraftServer, id: Identifier) {
        val level = server.getLevel(ResourceKey.create(Registries.DIMENSION, id)) ?: return
        val home = server.overworld()
        // The world spawn moved behind `LevelData.RespawnData`, which carries a `GlobalPos`.
        val spawn = home.levelData.respawnData.pos()
        for (player in level.players().toList()) {
            player.teleportTo(
                home, spawn.x + 0.5, spawn.y.toDouble(), spawn.z + 0.5,
                emptySet(), player.yRot, player.xRot, true,
            )
        }
    }

    /**
     * Deletes every Age an end has struck that nobody is in (design §5.3 "The dead link"): no link leads into one, so
     * nothing could reach it again. Asked as the server boots, before any Age opens, of where every player was saved.
     */
    private fun sweepTheEnded(server: MinecraftServer) {
        val saved = AgeSavedData.get(server)
        val now = server.overworld().gameTime
        val ended = saved.ages.filter { id -> saved.recipe(id)?.let { Cataclysms.hasEnded(server, it, now) } == true }
        if (ended.isEmpty()) return
        val occupied = dimensionsPlayersWereSavedIn(server)
        for (id in ended.filterNot { it in occupied }) {
            Constants.LOG.info("Sweeping Age {}: its end has struck and nobody is in it", id)
            delete(server, id)
        }
    }

    /** The dimension each player's save stands in, the host's included: nobody is online as the server boots. */
    private fun dimensionsPlayersWereSavedIn(server: MinecraftServer): Set<Identifier> {
        val folder = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).toFile()
        val saves = folder.listFiles { file -> file.name.endsWith(PLAYER_SAVE_SUFFIX) } ?: return emptySet()
        fun dimensionOf(save: java.io.File): Identifier? {
            val read = runCatching { NbtIo.readCompressed(save.toPath(), NbtAccounter.unlimitedHeap()) }.getOrNull()
            return read?.getString(SAVED_DIMENSION)?.orElse(null)?.let(Identifier::tryParse)
        }
        return saves.mapNotNull(::dimensionOf).toSet()
    }

    private const val PLAYER_SAVE_SUFFIX = ".dat"
    private const val SAVED_DIMENSION = "Dimension"

    /**
     * Makes every rename still owed from a server that stopped before it could, while no Age is open — so
     * each is a move of a closed folder.
     */
    private fun settleOwedRenames(server: MinecraftServer) {
        val saved = AgeSavedData.get(server)
        for ((from, to) in saved.pendingRenames.toList()) {
            val isStillAnAge = from in saved.ages && to !in saved.ages
            if (!isStillAnAge) {
                saved.forgetRename(from)
                continue
            }
            if (!RuntimeLevels.move(server, from, to)) {
                Constants.LOG.warn("Could not rename {} to {} at boot; it stays owed", from, to)
                continue
            }
            saved.rename(from, to)
            LevelAppearance.forget(ResourceKey.create(Registries.DIMENSION, from))
            Constants.LOG.info("Renamed Age {} to {}, owed since the last run", from, to)
        }
    }

    /** Re-opens every persisted Age. Call once per server start (from a loader lifecycle hook). */
    fun reloadSaved(server: MinecraftServer) {
        settleOwedRenames(server)
        sweepTheEnded(server)
        val ages = AgeSavedData.get(server).ages
        if (ages.isEmpty()) return
        Constants.LOG.info("Re-opening {} saved Age(s)", ages.size)
        for (id in ages) open(server, id)
    }
}
