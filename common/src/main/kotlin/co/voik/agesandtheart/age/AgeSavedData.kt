package co.voik.agesandtheart.age

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.BlockPos
import net.minecraft.resources.Identifier
import net.minecraft.server.MinecraftServer
import net.minecraft.util.datafix.DataFixTypes
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.world.level.saveddata.SavedDataType

/**
 * Persists which Ages exist and the [AgeRecipe] each was written from, plus a counter for minting ids,
 * so every one can be rebuilt on restart. Vanilla [SavedData] under the overworld's data storage.
 *
 * The recipe is the whole description: nothing about an Age's world lives anywhere else.
 *
 * **Saved through a codec**, which is all vanilla offers now — `SavedData.save(CompoundTag)` and its
 * `Factory` are gone, replaced by a [SavedDataType] carrying a `Codec`. That suits this class, whose
 * contents were already codec-shaped and were being hand-written into NBT around them.
 */
class AgeSavedData() : SavedData() {
    private val recipes: MutableMap<Identifier, AgeRecipe> = linkedMapOf()
    private var counter: Int = 0

    /**
     * How long anybody has spent in each Age, in ticks — **the one counted number §5.4 allows** (design
     * §5.2, settled 2026-09-10), and the only thing the mod keeps beside a recipe that is not the recipe.
     *
     * It exists because the deluge must advance *only while somebody is in the Age*, and there is nothing
     * to derive that from: an Age has no clock of its own, and vanilla's one "time spent here" counter is
     * per chunk. The licence is deliberately narrow — one counter for one bounded, resolving phenomenon,
     * not a ledger — and every register that can still pass §5.4's legibility test must.
     *
     * Absent for an Age nobody has stood in, which reads as zero. Written only for Ages that have a number
     * worth keeping, so an ordinary save gains nothing.
     */
    private val presence: MutableMap<Identifier, Long> = linkedMapOf()

    /** Ages waiting to be moved to a new id, keyed on where they are now — see [renameLater]. */
    private val renames: MutableMap<Identifier, Identifier> = linkedMapOf()

    /** Ages a player has set foot in, which is all "You and I Will Live Here… Forever" asks. */
    private val visited: MutableSet<Identifier> = linkedSetOf()

    /** Where each Age's fissures lead, for an Age a book has been thrown into — see [FissureExit]. */
    private val fissureExits: MutableMap<Identifier, FissureExit> = linkedMapOf()

    /** Where each Age's `arrival` was found, searched once and kept, or null where it was searched for and is not near. */
    private val linkedIn: MutableMap<Identifier, BlockPos?> = linkedMapOf()

    /** When each Age its richness collapses first had ground, which outlives the Age — see [breakGround]. */
    private val groundBroken: MutableMap<WrittenOnce, Long> = linkedMapOf()

    private constructor(
        written: List<WrittenAge>,
        counter: Int,
        presence: List<TimeSpent>,
        renames: List<PendingRename>,
        visited: List<Identifier>,
        fissureExits: List<LedFissures>,
        linkedIn: List<FoundLinkIn>,
        groundBroken: List<BrokenGround>,
    ) : this() {
        written.forEach { recipes[it.id] = it.recipe }
        this.counter = counter
        presence.forEach { this.presence[it.id] = it.ticks }
        renames.forEach { this.renames[it.from] = it.to }
        this.visited += visited
        fissureExits.forEach { this.fissureExits[it.age] = it.exit }
        linkedIn.forEach { this.linkedIn[it.age] = it.at.orElse(null) }
        groundBroken.forEach { this.groundBroken[WrittenOnce(it.seed, it.writtenAt)] = it.at }
    }

    /** When the Age [recipe] describes first had ground, or null where it has had none or nobody asked to know. */
    fun groundBrokeAt(recipe: AgeRecipe): Long? = groundBroken[WrittenOnce(recipe.seed, recipe.writtenAt)]

    /**
     * Records that the Age [recipe] describes first had ground at [time]. Filed by its writing rather than its id, and
     * kept when the Age is removed, so an Age made again from the same book is as old as the first.
     */
    fun breakGround(recipe: AgeRecipe, time: Long) {
        if (groundBroken.putIfAbsent(WrittenOnce(recipe.seed, recipe.writtenAt), time) == null) setDirty()
    }

    /** Whether [id]'s `arrival` has been searched for. */
    fun hasSearchedForLinkIn(id: Identifier): Boolean = id in linkedIn

    /** Where [id]'s `arrival` was found, or null where it was not or has not been searched for. */
    fun linkInOf(id: Identifier): BlockPos? = linkedIn[id]

    /** Keeps where [id]'s `arrival` was found, or that it was not. */
    fun rememberLinkIn(id: Identifier, at: BlockPos?) {
        linkedIn[id] = at
        setDirty()
    }

    /** Where [id]'s fissures lead, or null where no book has said and they lead home. */
    fun fissureExitOf(id: Identifier): FissureExit? = fissureExits[id]

    /** Leads every fissure in [id] to [exit], until another book says otherwise. */
    fun leadFissures(id: Identifier, exit: FissureExit) {
        if (fissureExits.put(id, exit) != exit) setDirty()
    }

    /** Every rename still owed, from where each Age is to where it is going. */
    val pendingRenames: Map<Identifier, Identifier> get() = renames

    /** Records that [from] is to become [to], which holds [to] for it until then ([isReserved]). */
    fun renameLater(from: Identifier, to: Identifier) {
        renames[from] = to
        setDirty()
    }

    /** Whether [id] is held for an Age still to be renamed to it. */
    fun isReserved(id: Identifier): Boolean = id in renames.values

    fun forgetRename(from: Identifier) {
        if (renames.remove(from) != null) setDirty()
    }

    /** Every Age that exists, in the order they were written. */
    val ages: Set<Identifier> get() = recipes.keys

    fun add(id: Identifier, recipe: AgeRecipe) {
        if (recipes.put(id, recipe) != recipe) setDirty()
    }

    fun remove(id: Identifier) {
        if (recipes.remove(id) != null) setDirty()
        // A binned Age's clock goes with it, or an id minted again later would inherit somebody else's
        // drowning.
        if (presence.remove(id) != null) setDirty()
        if (visited.remove(id)) setDirty()
        // And a rename owed to it, which would otherwise hold its new id for ever.
        forgetRename(id)
        if (fissureExits.remove(id) != null) setDirty()
        if (id in linkedIn) {
            linkedIn.remove(id)
            setDirty()
        }
    }

    /** Files [from]'s recipe and clock under [to] instead, for an Age whose folder has moved there. */
    fun rename(from: Identifier, to: Identifier) {
        val recipe = recipes.remove(from) ?: return
        recipes[to] = recipe
        presence.remove(from)?.let { presence[to] = it }
        if (visited.remove(from)) visited += to
        fissureExits.remove(from)?.let { fissureExits[to] = it }
        if (from in linkedIn) linkedIn[to] = linkedIn.remove(from)
        renames.remove(from)
        setDirty()
    }

    /** The recipe [id] was written from, or null where no Age of that id exists. */
    fun recipe(id: Identifier): AgeRecipe? = recipes[id]

    /** Whether any player has ever set foot in [id]. */
    fun hasBeenVisited(id: Identifier): Boolean = id in visited

    fun visit(id: Identifier) {
        if (visited.add(id)) setDirty()
    }

    /** How many ticks somebody has been standing in [id], counting no faster for a crowd. */
    fun presenceIn(id: Identifier): Long = presence[id] ?: 0L

    /**
     * One more tick of somebody being in [id].
     *
     * **"Any player present", never the sum of them** (Jonah, 2026-09-12). Counting per player would make
     * a busy server drown an Age four times faster than a quiet one, and would take away the thing a
     * writer can read off their own book — how long until the sea gets where it is going.
     *
     * Marked dirty every tick it advances, which is what `setDirty` is for; the save itself is written on
     * the world's own schedule rather than on ours.
     */
    fun spendATickIn(id: Identifier) {
        presence[id] = presenceIn(id) + 1L
        setDirty()
    }

    /** Set how long somebody has been in [id] outright — `/age instability rained`, for testing a deluge. */
    fun setPresenceIn(id: Identifier, ticks: Long) {
        presence[id] = ticks.coerceAtLeast(0L)
        setDirty()
    }

    /** Returns the next distinct Age index (1, 2, 3, …), persisting the advance. */
    fun allocateIndex(): Int {
        counter += 1
        setDirty()
        return counter
    }

    companion object {
        private const val NAME = "agesandtheart_ages"

        private val CODEC: Codec<AgeSavedData> = RecordCodecBuilder.create { instance ->
            instance.group(
                WrittenAge.LIST_CODEC.fieldOf("recipes")
                    .forGetter { saved -> saved.recipes.map { (id, recipe) -> WrittenAge(id, recipe) } },
                Codec.INT.optionalFieldOf("counter", 0).forGetter { it.counter },
                TimeSpent.LIST_CODEC.optionalFieldOf("presence", emptyList())
                    .forGetter { saved -> saved.presence.map { (id, ticks) -> TimeSpent(id, ticks) } },
                PendingRename.LIST_CODEC.optionalFieldOf("renames", emptyList())
                    .forGetter { saved -> saved.renames.map { (from, to) -> PendingRename(from, to) } },
                Identifier.CODEC.listOf().optionalFieldOf("visited", emptyList()).forGetter { it.visited.toList() },
                LedFissures.LIST_CODEC.optionalFieldOf("fissure_exits", emptyList())
                    .forGetter { saved -> saved.fissureExits.map { (age, exit) -> LedFissures(age, exit) } },
                FoundLinkIn.LIST_CODEC.optionalFieldOf("linked_in", emptyList())
                    .forGetter { saved -> saved.linkedIn.map { (age, at) -> FoundLinkIn(age, java.util.Optional.ofNullable(at)) } },
                BrokenGround.LIST_CODEC.optionalFieldOf("ground_broken", emptyList())
                    .forGetter { saved -> saved.groundBroken.map { (age, at) -> BrokenGround(age.seed, age.writtenAt, at) } },
            ).apply(instance, ::AgeSavedData)
        }

        /**
         * Ages carry no data-fixer type of their own. [DataFixTypes.LEVEL] is named because the record
         * demands one and this data lives beside the level's; nothing here is ever fixed up, since an Age
         * is rebuilt from its recipe rather than migrated.
         */
        private val TYPE: SavedDataType<AgeSavedData> =
            SavedDataType(Identifier.withDefaultNamespace(NAME), ::AgeSavedData, CODEC, DataFixTypes.LEVEL)

        /** Loads (or creates) the Age registry for this server, from the overworld's data storage. */
        fun get(server: MinecraftServer): AgeSavedData = server.overworld().dataStorage.computeIfAbsent(TYPE)
    }
}

/**
 * One Age's row in the save file: which Age, and the recipe it was written from.
 *
 * A list of rows rather than a map keyed by id, because NBT compounds are unordered and the order Ages
 * were written in is worth keeping — it is what `/age list` shows.
 */
private data class WrittenAge(val id: Identifier, val recipe: AgeRecipe) {
    companion object {
        val LIST_CODEC: Codec<List<WrittenAge>> = RecordCodecBuilder.create { instance ->
            instance.group(
                Identifier.CODEC.fieldOf("id").forGetter(WrittenAge::id),
                // Inlined rather than nested, so a row reads as one flat record.
                AgeRecipe.MAP_CODEC.forGetter(WrittenAge::recipe),
            ).apply(instance, ::WrittenAge)
        }.listOf()
    }
}

/**
 * One Age's clock: how long anybody has stood in it, in ticks.
 *
 * A row rather than a map entry for [WrittenAge]'s reason — and separate from that row rather than a field
 * on it, because the recipe is the Age's description and this is emphatically not. Anything reading the
 * save should be able to see at a glance which half is which.
 */
private data class TimeSpent(val id: Identifier, val ticks: Long) {
    companion object {
        val LIST_CODEC: Codec<List<TimeSpent>> = RecordCodecBuilder.create { instance ->
            instance.group(
                Identifier.CODEC.fieldOf("id").forGetter(TimeSpent::id),
                Codec.LONG.fieldOf("ticks").forGetter(TimeSpent::ticks),
            ).apply(instance, ::TimeSpent)
        }.listOf()
    }
}

/** One writing of an Age, by what its book and its recipe both carry whatever becomes of its id. */
private data class WrittenOnce(val seed: Long, val writtenAt: Long)

/** When one Age first had ground, by its writing. */
private data class BrokenGround(val seed: Long, val writtenAt: Long, val at: Long) {
    companion object {
        val LIST_CODEC: Codec<List<BrokenGround>> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.LONG.fieldOf("seed").forGetter(BrokenGround::seed),
                Codec.LONG.fieldOf("written_at").forGetter(BrokenGround::writtenAt),
                Codec.LONG.fieldOf("at").forGetter(BrokenGround::at),
            ).apply(instance, ::BrokenGround)
        }.listOf()
    }
}

/** Where one Age's `arrival` was found, or nothing where it was searched for and is not near. */
private data class FoundLinkIn(val age: Identifier, val at: java.util.Optional<BlockPos>) {
    companion object {
        val LIST_CODEC: Codec<List<FoundLinkIn>> = RecordCodecBuilder.create { instance ->
            instance.group(
                Identifier.CODEC.fieldOf("age").forGetter(FoundLinkIn::age),
                BlockPos.CODEC.optionalFieldOf("at").forGetter(FoundLinkIn::at),
            ).apply(instance, ::FoundLinkIn)
        }.listOf()
    }
}

/** One Age's fissures and where a book has led them. */
private data class LedFissures(val age: Identifier, val exit: FissureExit) {
    companion object {
        val LIST_CODEC: Codec<List<LedFissures>> = RecordCodecBuilder.create { instance ->
            instance.group(
                Identifier.CODEC.fieldOf("age").forGetter(LedFissures::age),
                FissureExit.CODEC.fieldOf("exit").forGetter(LedFissures::exit),
            ).apply(instance, ::LedFissures)
        }.listOf()
    }
}

/** One Age waiting to be moved from the id it has to the one held for it. */
private data class PendingRename(val from: Identifier, val to: Identifier) {
    companion object {
        val LIST_CODEC: Codec<List<PendingRename>> = RecordCodecBuilder.create { instance ->
            instance.group(
                Identifier.CODEC.fieldOf("from").forGetter(PendingRename::from),
                Identifier.CODEC.fieldOf("to").forGetter(PendingRename::to),
            ).apply(instance, ::PendingRename)
        }.listOf()
    }
}
