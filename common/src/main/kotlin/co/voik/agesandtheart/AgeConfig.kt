package co.voik.agesandtheart

import co.voik.agesandtheart.age.richness.BlockWorths
import co.voik.agesandtheart.content.ArcCrystalBlock
import com.mojang.serialization.Codec
import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.util.StringRepresentable
import net.neoforged.neoforge.common.ModConfigSpec

/**
 * What a server may change about the mod, as a spec the game's own config screens can read.
 *
 * **NeoForge's `ModConfigSpec`, and on Fabric the same classes from Forge Config API Port**
 * (`notes/decisions.md`, "Config"). Config screens work one of two ways — they introspect a spec they already
 * know, or they host a screen the mod writes — and only the first is what compatibility means. This spec
 * is shown by Cloth Config's screen where it is installed ([co.voik.agesandtheart.client.settings.ClothSettings]) and by
 * NeoForge's own `ConfigurationScreen` where it is not — the Mods page's Config button on NeoForge, Mod Menu's on
 * Fabric — each showing whatever is defined here with no further code, as any other tool that reads a spec can.
 *
 * Written once in `common` rather than twice behind [co.voik.agesandtheart.platform.Services]. The port
 * publishes its API under the original package names for exactly this, and there is nothing
 * platform-divergent about a boolean: restating each option per loader would be two files holding one
 * truth, which is the split the SPI exists to prevent elsewhere rather than to create.
 *
 * **`SERVER` is the type, and it is doing real work.** It is loaded on both sides, **overridable per
 * world**, and synced to clients — so a setting can differ between one save and the next without a player
 * carrying the last world's answer into this one. Anything visual would want `CLIENT` and its own spec.
 */
object AgeConfig {

    /**
     * Whether a villager will work a writer's desk (the plan's "can be done any time" list).
     *
     * Read **live** by both of the profession's job-site predicates rather than gating registration,
     * which is not a thing a frozen registry allows: the profession exists on every server, and this
     * decides whether anyone may hold it. That is also what makes turning it off take effect at once —
     * `heldJobSite` stops matching, so writers already at a desk give it up.
     */
    val writerProfession: ModConfigSpec.BooleanValue

    /**
     * Whether linking hunts outward from an Age's origin for ground above the waterline.
     *
     * The search is the most expensive thing a first link does — every candidate column is a full run of
     * the generator's density functions — and a bound book's panel now shows where it puts you, so a
     * server can decide that arriving where the Age happens to put you is the visitor's problem to prepare
     * for.
     */
    val searchForSolidGround: ModConfigSpec.BooleanValue

    /**
     * When an Age's terrain is made ready, which decides who waits for it.
     *
     * The first look at an Age generates its ring from nothing and costs tens of seconds; every look after
     * that loads the same chunks from disk in a tenth of a second. So the question is never how fast that
     * is, only who is sitting through it.
     */
    val agePreload: ModConfigSpec.EnumValue<WarmAgesWhen>

    /** What a bound book's panel shows: the Age live, a map of where it would put you, or nothing. */
    val panelMode: ModConfigSpec.EnumValue<PanelView>

    /**
     * Whether the fusion-compounder makes what nothing else in the game can — one switch a recipe, named by
     * the recipe's `allowed_by` (design §7.1.2). Read live by the recipe, so turning one off takes effect at
     * once. **Off by default only where the output cannot be broken in survival** (Jonah, 2026-11-12) — bedrock,
     * reinforced deepslate, an end portal frame — since a player who can place it can build what nobody else can
     * break; what is merely unobtainable otherwise is on.
     */
    val compoundsBedrock: ModConfigSpec.BooleanValue
    val compoundsReinforcedDeepslate: ModConfigSpec.BooleanValue
    val compoundsBuddingAmethyst: ModConfigSpec.BooleanValue
    val compoundsHeavyCore: ModConfigSpec.BooleanValue

    val compoundsEndPortalFrame: ModConfigSpec.BooleanValue
    val compoundsAncientDebris: ModConfigSpec.BooleanValue
    val compoundsIce: ModConfigSpec.BooleanValue
    val compoundsQuartz: ModConfigSpec.BooleanValue

    /**
     * Whether the drying rack turns rotten flesh into leather. Read live by the recipe, so turning it off
     * takes effect at once, and the recipe is then missing from the rack's list too.
     */
    val driesLeather: ModConfigSpec.BooleanValue

    /**
     * Whether plasma let loose destroys the blocks it erupts through and bursts beside (design §7.1.2). Off,
     * it still erupts through the air, burns what it touches and hurts with its bursts, but leaves every
     * block standing: a released container is otherwise a block-deleter in a player's hands.
     */
    val plasmaAnnihilates: ModConfigSpec.BooleanValue

    /**
     * How many phenomena may be running at once, and over what — see
     * [co.voik.agesandtheart.age.phenomena.PhenomenaCeiling]. Read live.
     */
    val maxPhenomena: ModConfigSpec.IntValue
    val phenomenaLimitScope: ModConfigSpec.EnumValue<CeilingCovers>

    /** How hard a gale or a blizzard pushes whatever is out in it, as a share of the most it may — see `Gale.pushStrength`. */
    val windStrength: ModConfigSpec.DoubleValue
    val tornadoesDestroyBlocks: ModConfigSpec.BooleanValue

    /**
     * How many Ages go on ticking with nobody in them, the most recently visited first — see Ephemeris's
     * `RuntimeLevelResting`. Read live, about once a second.
     */
    val agesKeptRunning: ModConfigSpec.IntValue

    /**
     * What the Ages written from now on are made unstable by (design §2 "Extravagance"). **Read only as an Age is
     * written**, whose recipe and book keep it (`AgeRecipe.terms`): changing it changes no Age that exists.
     */
    val instabilityMode: ModConfigSpec.EnumValue<InstabilityMode>

    /** What an owner scores blocks, tags and materials for richness, over the pack's own ([BlockWorths.readLine]). */
    val richnessScores: ModConfigSpec.ConfigValue<List<String>>

    /** How long an Age that collapses from richness lasts, in seconds from its first ground. */
    val richAgesLastSeconds: ModConfigSpec.IntValue

    /** How many charges a supercharged block of arc crystal holds, each spent by one use (design §7.1.2). Read live. */
    val chargesInABlock: ModConfigSpec.IntValue

    /** Whether a player holding a coconut half in each hand walks to the sound of hooves. */
    val coconutHoofbeats: ModConfigSpec.BooleanValue

    /** The spec each loader hands to its own config system. */
    val SPEC: ModConfigSpec

    init {
        val builder = ModConfigSpec.Builder()
        builder.comment("Villagers").translation(translationOf(VILLAGERS)).push(VILLAGERS)
        writerProfession = builder
            .comment(
                "Enable writer villager profession",
            )
            .translation(translationOf("writer_profession"))
            .define("writerProfession", true)
        builder.pop()
        builder.comment("Linking").translation(translationOf(LINKING)).push(LINKING)
        searchForSolidGround = builder
            .comment(
                "Look for solid ground when players arrive in an Age. Expensive, disabling can improve",
                "performance, but may place players in danger",
            )
            .translation(translationOf("search_for_solid_ground"))
            .define("searchForSolidGround", true)
        agePreload = builder
            .comment(
                "Terrain preloading strategy. ON_CREATE: as soon as a book is bound or looted. ON_HOLD: when a",
                "book is held in hand. ON_OPEN: wait until the book is opened.",
            )
            .translation(translationOf("age_preload"))
            .defineEnum("agePreload", WarmAgesWhen.ON_CREATE)
        panelMode = builder
            .comment(
                "PREVIEW: Render Age terrain. Expensive. MAP: use a map display, better performance. OFF: just",
                "show the panel mist. Best performance",
            )
            .translation(translationOf("panel_mode"))
            .defineEnum("panelMode", PanelView.PREVIEW)
        builder.pop()
        builder.comment("Fusion compounder").translation(translationOf(FUSION_COMPOUNDER)).push(FUSION_COMPOUNDER)
        compoundsBedrock = builder
            .comment(
                "Compounders may make bedrock",
            )
            .translation(translationOf("compounds_bedrock"))
            .define("compoundsBedrock", false)
        compoundsReinforcedDeepslate = builder
            .comment("Compounders may make reinforced deepslate")
            .translation(translationOf("compounds_reinforced_deepslate"))
            .define("compoundsReinforcedDeepslate", false)
        compoundsBuddingAmethyst = builder
            .comment("Compounders may make budding amethyst")
            .translation(translationOf("compounds_budding_amethyst"))
            .define("compoundsBuddingAmethyst", true)
        compoundsHeavyCore = builder
            .comment("Compounders may make heavy cores")
            .translation(translationOf("compounds_heavy_core"))
            .define("compoundsHeavyCore", true)
        compoundsEndPortalFrame = builder
            .comment(
                "Compounders may make end portal frames",
            )
            .translation(translationOf("compounds_end_portal_frame"))
            .define("compoundsEndPortalFrame", false)
        compoundsAncientDebris = builder
            .comment("Compounders may make ancient debris")
            .translation(translationOf("compounds_ancient_debris"))
            .define("compoundsAncientDebris", true)
        compoundsIce = builder
            .comment("Compounders may make ice")
            .translation(translationOf("compounds_ice"))
            .define("compoundsIce", true)
        compoundsQuartz = builder
            .comment("Compounders may make quartz")
            .translation(translationOf("compounds_quartz"))
            .define("compoundsQuartz", true)
        builder.pop()
        builder.comment("Drying rack").translation(translationOf(DRYING_RACK)).push(DRYING_RACK)
        driesLeather = builder
            .comment(
                "Drying racks can turn rotten flesh into leather",
            )
            .translation(translationOf("dries_leather"))
            .define("driesLeather", true)
        builder.pop()
        builder.comment("Arc crystal").translation(translationOf(ARC_CRYSTAL)).push(ARC_CRYSTAL)
        chargesInABlock = builder
            .translation(translationOf("charges_in_a_block"))
            .defineInRange("chargesInABlock", DEFAULT_CHARGES_IN_A_BLOCK, FEWEST_CHARGES_IN_A_BLOCK, ArcCrystalBlock.MOST_CHARGES)
        builder.pop()
        builder.comment("Plasma").translation(translationOf(PLASMA)).push(PLASMA)
        plasmaAnnihilates = builder
            .comment(
                "Plasma may instantly annihilate most blocks",
            )
            .translation(translationOf("plasma_annihilates"))
            .define("plasmaAnnihilates", true)
        builder.pop()
        builder.comment("Phenomena").translation(translationOf(PHENOMENA)).push(PHENOMENA)
        maxPhenomena = builder
            .comment(
                "Number of phenomena that may run concurrently. Additional phenomena will queue. 0 for no limit",
            )
            .translation(translationOf("max_phenomena"))
            .defineInRange("maxPhenomena", DEFAULT_PHENOMENA_AT_ONCE, 0, MOST_PHENOMENA_AT_ONCE)
        phenomenaLimitScope = builder
            .comment(
                "PER_AGE: phenomena limit is per Age WHOLE_SERVER: Phenomena limit applies across all Ages",
            )
            .translation(translationOf("phenomena_limit_scope"))
            .defineEnum("phenomenaLimitScope", CeilingCovers.PER_AGE)
        windStrength = builder
            .comment(
                "0: Wind storms cannot push 1: wind can push up to the point that it's still possible to move",
                "against it by sprinting",
            )
            .translation(translationOf("wind_strength"))
            .defineInRange("windStrength", DEFAULT_GALE_WIND, 0.0, 1.0)
        tornadoesDestroyBlocks = builder
            .comment(
                "Whether tornadoes can destroy and displace blocks",
            )
            .translation(translationOf("tornadoes_destroy_blocks"))
            .define("tornadoesDestroyBlocks", true)
        builder.pop()
        builder.comment("Instability").translation(translationOf(INSTABILITY)).push(INSTABILITY)
        instabilityMode = builder
            .comment(
                "INCOHERENCE: words that contradict each other make an Age unstable. RICHNESS: writing in valuable",
                "blocks does. BOTH: both do. NONE: Ages are never unstable.",
                "Applies to Ages written from then on",
            )
            .translation(translationOf("instability_mode"))
            .defineEnum("instabilityMode", InstabilityMode.INCOHERENCE)
        richnessScores = builder
            .comment(
                "Changes what a block counts for when instability comes from richness, one a line: block = score.",
                "0 never counts. 1 collapses an Age made of it. 1000 collapses any Age that has more of it at all.",
                "Also takes a block tag, #c:ores/tin = 0.5, or a whole material, iron = 0. The materials are",
                "listed in data/agesandtheart/art/richness.json. Applies to Ages written from then on",
            )
            .translation(translationOf("richness_scores"))
            .defineListAllowEmpty("richnessScores", emptyList(), { "minecraft:iron_block = 1.0" }) { line ->
                line is String && BlockWorths.readLine(line) != null
            }
        richAgesLastSeconds = builder
            .comment(
                "How many seconds an Age that collapses from richness lasts, from when its first ground is made.",
                "0: it is already over when its book is bound. Applies to Ages written from then on",
            )
            .translation(translationOf("rich_ages_last"))
            .defineInRange("richAgesLastSeconds", DEFAULT_RICH_AGES_LAST, 0, LONGEST_RICH_AGES_LAST)
        builder.pop()
        builder.comment("Pause idle Ages").translation(translationOf(RESTING)).push(RESTING)
        agesKeptRunning = builder
            .comment(
                "Minimum number of Ages to always simulate. When the number of total Ages exceeds this number,",
                "Ages that haven't been visited or otherwise activated in a while will suspend simulation to",
                "save resources.",
            )
            .translation(translationOf("ages_kept_running"))
            .defineInRange("agesKeptRunning", DEFAULT_AGES_KEPT_RUNNING, FEWEST_AGES_KEPT_RUNNING, MOST_AGES_KEPT_RUNNING)
        builder.pop()
        builder.comment("Easter eggs").translation(translationOf(EASTER_EGGS)).push(EASTER_EGGS)
        coconutHoofbeats = builder
            .comment("The coconut easter egg...")
            .translation(translationOf("coconut_hoofbeats"))
            .define("coconutHoofbeats", true)
        builder.pop()
        SPEC = builder.build()
    }

    /** Where a screen looks for an option's name, the generated screens reading these rather than the key. */
    private fun translationOf(option: String): String = "config.${Constants.MOD_ID}.$option"


    private const val VILLAGERS = "villagers"

    private const val LINKING = "linking"

    private const val FUSION_COMPOUNDER = "fusion_compounder"
    private const val DRYING_RACK = "drying_rack"

    private const val ARC_CRYSTAL = "arc_crystal"
    private const val DEFAULT_CHARGES_IN_A_BLOCK = 9
    private const val FEWEST_CHARGES_IN_A_BLOCK = 1

    private const val PLASMA = "plasma"

    private const val PHENOMENA = "phenomena"
    private const val DEFAULT_PHENOMENA_AT_ONCE = 2
    private const val MOST_PHENOMENA_AT_ONCE = 64
    private const val DEFAULT_GALE_WIND = 0.4

    private const val INSTABILITY = "instability"
    private const val DEFAULT_RICH_AGES_LAST = 300

    /** Three of Minecraft's days. */
    private const val LONGEST_RICH_AGES_LAST = 3_600

    private const val RESTING = "resting"
    private const val DEFAULT_AGES_KEPT_RUNNING = 50
    private const val FEWEST_AGES_KEPT_RUNNING = 1
    private const val MOST_AGES_KEPT_RUNNING = 100

    private const val EASTER_EGGS = "easter_eggs"
}

/** What an Age is made unstable by. */
enum class InstabilityMode(val key: String) : StringRepresentable {
    /** Its book's contradictions. */
    INCOHERENCE("incoherence"),

    /** How much of what is meant to stay scarce the book writes in, and not its contradictions. */
    RICHNESS("richness"),

    /** The two together. */
    BOTH("both"),

    /** Nothing: its flaws are kept and still shown at the desk, and buy no manifestation and no end. */
    NONE("none"),
    ;

    val chargesForRichness: Boolean get() = this == RICHNESS || this == BOTH

    override fun getSerializedName(): String = key

    companion object {
        val CODEC: Codec<InstabilityMode> = StringRepresentable.fromEnum(InstabilityMode::values)
        val STREAM_CODEC: StreamCodec<ByteBuf, InstabilityMode> = ByteBufCodecs.VAR_INT.map(entries::get, InstabilityMode::ordinal)
    }
}

/** What one ceiling on running phenomena is shared by. */
enum class CeilingCovers {
    PER_AGE,
    WHOLE_SERVER,
}

/**
 * The moment an Age's terrain is generated, before anybody is waiting on it.
 *
 * Every value names a moment that has already happened by the time a panel is opened, except the last,
 * which names the panel itself.
 */
enum class WarmAgesWhen {
    /**
     * The moment the book's Age is decided: as it is bound at a desk, or as a found one writes itself.
     *
     * Earlier than anything else can be, because until a book is bound it describes no world at all.
     */
    ON_CREATE,

    /** Only once a bound book is in hand. */
    ON_HOLD,

    /** Not until the panel asks, which is where the whole cost lands on the person who opened it. */
    ON_OPEN,
}

/** What a bound book's panel shows. */
enum class PanelView {
    /** The Age itself, moving, as a second world on the client. */
    PREVIEW,

    /** A map of the ground around the arrival, read off the Age's chunks on the server. */
    MAP,

    /** Nothing but the mist. */
    OFF,
}
