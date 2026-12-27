package co.voik.agesandtheart

import co.voik.agesandtheart.age.cataclysm.Cataclysms
import co.voik.agesandtheart.compat.CreateLevels
import co.voik.agesandtheart.content.ArcHover
import co.voik.agesandtheart.content.LightRiding
import co.voik.agesandtheart.content.PhasmiumBlink
import co.voik.agesandtheart.platform.Services
import co.voik.agesandtheart.station.MachineCatalogPayload
import co.voik.agesandtheart.worldgen.fissure.HomeLanding
import co.voik.agesandtheart.age.cataclysm.AwayForTheEnd
import co.voik.agesandtheart.age.consequence.FallingRubble
import co.voik.agesandtheart.age.consequence.Dispositions
import co.voik.agesandtheart.age.consequence.Taming
import co.voik.agesandtheart.age.consequence.ChargedCreatures
import co.voik.agesandtheart.age.consequence.TemptationsHerePayload
import co.voik.agesandtheart.age.consequence.StillCreatures
import co.voik.agesandtheart.age.consequence.WrittenCreatures
import co.voik.agesandtheart.age.consequence.StrangeGravity
import co.voik.agesandtheart.worldgen.structure.LocalMaps
import co.voik.agesandtheart.worldgen.structure.RandomPaintings
import net.minecraft.world.entity.Entity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.entity.decoration.ItemFrame
import net.minecraft.world.entity.decoration.painting.Painting
import co.voik.agesandtheart.advancement.AgeTriggers
import co.voik.agesandtheart.advancement.Arrival
import co.voik.agesandtheart.age.AgeSavedData
import co.voik.agesandtheart.generation.Ages
import co.voik.agesandtheart.generation.LinkInPoint
import co.voik.agesandtheart.age.consequence.Worsening
import co.voik.agesandtheart.age.consequence.Wounds
import co.voik.agesandtheart.age.phenomena.AgeWeather
import co.voik.agesandtheart.age.phenomena.PhenomenaCeiling
import co.voik.agesandtheart.age.phenomena.StormFootprints
import co.voik.agesandtheart.age.phenomena.StormSightings
import co.voik.agesandtheart.optics.LevelLight
import co.voik.agesandtheart.optics.SeenConduits
import co.voik.agesandtheart.page.PageLearning
import co.voik.agesandtheart.book.BookFinders
import co.voik.agesandtheart.book.LecternBooks
import co.voik.agesandtheart.book.panel.PanelMapViews
import co.voik.agesandtheart.book.panel.PanelViews
import co.voik.agesandtheart.book.panel.PanelWarming
import co.voik.agesandtheart.content.AgeContent
import co.voik.agesandtheart.content.ChargedMetal
import co.voik.agesandtheart.content.DeepWaterLogging
import co.voik.agesandtheart.content.PalmWood
import co.voik.agesandtheart.content.Plasma
import co.voik.agesandtheart.content.PlasmaBurst
import co.voik.agesandtheart.mixin.FireBlockInvoker
import co.voik.agesandtheart.content.ProtectiveSuit
import co.voik.agesandtheart.content.Wardens
import co.voik.agesandtheart.generation.Skies
import co.voik.agesandtheart.worldgen.fissure.RubbleArrivals
import co.voik.agesandtheart.worldgen.fissure.TheFall
import co.voik.ephemeris.LevelWeather
import co.voik.ephemeris.RuntimeLevelResting
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.DispenserBlock
import net.minecraft.world.InteractionHand
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.chunk.ChunkAccess

/**
 * Shared initialisation, and what the server does on each event, invoked by each loader's entrypoint.
 * Common code sees only the vanilla codebase plus our own abstractions; how each loader subscribes to an
 * event stays in the loader entrypoints, which call the matching function here and do nothing else.
 */
object CommonSetup {
    fun init() {
        // An Age keeps weather of its own — the seam is the library's, what an Age asks for is ours.
        LevelWeather.source { level -> AgeWeather.of(level) }
        // And stands still when nobody has been in it lately, past as many as the server keeps running.
        RuntimeLevelResting.keepAwake { AgeConfig.agesKeptRunning.get() }
        // And is dressed and aired as it opens, by whichever route opened it.
        Ages.attach()
        Skies.attach()
        // And an Age waiting to be warmed is taken off the queue when it is deleted.
        PanelWarming.attach()
        // And Create, where it is installed, is told of every Age that opens and closes.
        CreateLevels.attach()
        // Does nothing at all unless one of our own tools started this server — see [LauncherWatch].
        LauncherWatch.attach()
        Constants.LOG.info("Ages and the Art initialising")
    }

    /**
     * Shared work that cannot be done until every block, item and fluid of ours exists.
     *
     * **A second entry point because registration is where the loaders differ most.** Fabric registers
     * during its init call and NeoForge on a mod-bus event, so "after `init`" means nothing that both can
     * honour — each calls this at the point it knows its own content is in.
     */
    fun afterContentRegistered() {
        DeepWaterLogging.settleTheCache()
        // The palm burns as birch does. `FireBlock` keeps its table private, and this is the door into it.
        val fire = Blocks.FIRE as FireBlockInvoker
        for ((block, ignites, burns) in PalmWood.flammable) fire.`agesandtheart$setFlammable`(block, ignites, burns)
        // A dead yema sapling burns as the dead bush it otherwise is.
        fire.`agesandtheart$setFlammable`(AgeContent.DEAD_PAPER_TREE_SAPLING_BLOCK, CATCHES_AS_A_DEAD_BUSH_DOES, BURNS_AS_A_DEAD_BUSH_DOES)
        // Yema planks burn as vanilla's planks do.
        fire.`agesandtheart$setFlammable`(AgeContent.PAPER_TREE_PLANKS_BLOCK, CATCHES_AS_PLANKS_DO, BURNS_AS_PLANKS_DO)
        // A spent fuel's empty unit, which the item builder could not name before the unit was registered.
        Plasma.leaveTheUnitBehind()
        // A dispenser throws a flash bomb as it does a snowball; vanilla lists only its own projectiles.
        DispenserBlock.registerProjectileBehavior(AgeContent.FLASH_BOMB)
    }

    /** The end of every server tick. */
    fun serverTick(server: MinecraftServer) {
        // Whatever an Age does, which is more than whatever befalls it.
        AgeTick.tick(server)
        // What storms are in each level's sky, told to its players whether or not the storms themselves are tracked.
        StormSightings.tick(server)
        // And the ground each storm found, kept while its craters land so the later ones dig into the earlier.
        StormFootprints.tick(server)
        // And where each spawn compass points, for whoever has arrived somewhere since the last tick.
        LinkInPoint.tick(server)
        // And what a deretheni suit keeps off its wearer, which is the half of that no attribute can reach.
        ProtectiveSuit.tick(server)
        // And whoever arc crystal boots hold up, given creative's flight while held and none once they are not.
        ArcHover.tick(server)
        // And whoever blinked on phasmium boots, put through their portal once it has opened.
        PhasmiumBlink.tick(server)
        // And what light the conduits anybody can see carry, which keeps their lines worked.
        SeenConduits.tick(server)
        // And the optics joined to some that tick and too far off to tick themselves, before anybody rides their light.
        LevelLight.tick(server)
        // And whoever jumped or fell into a laser in astrite boots, taken into it.
        LightRiding.tick(server)
        // And every charged machine anybody is standing near — every level, not only the Ages, since crystal
        // carried home through a book has to work where it is set down.
        ChargedMetal.stir(server)
        // And the linking panel's own beat: an open the pace was holding, and a lectern's panel its viewer has left.
        PanelViews.tick(server)
        // And rubble a tear or a cave-in threw down, gone once it has fallen far enough down the hole.
        FallingRubble.tick(server)
        // And the arrivals visitors were sent to before their ground was built, carved once it is.
        Ages.openUpWaitingArrivals()
        // And the charged creatures that died last tick, and whatever their blasts have killed since.
        ChargedCreatures.burst()
        // And whoever has fallen through one of an Age's tears and come out of the bottom of the field.
        TheFall.letGo(server)
        // And the rubble the tears have sent home, a little at a time.
        RubbleArrivals.letDown(server)
        // And the maps structures hang of the ground around them, kept drawn while anybody is near.
        LocalMaps.tick(server)
    }

    /**
     * The server having stopped. An integrated server stops while the game goes on and the next world reuses
     * Age ids, so what belongs to a server rather than to one of its levels is dropped here; what belongs to
     * a level is keyed weakly on it and goes with it.
     */
    fun serverStopped() {
        PanelWarming.serverStopped()
        LocalMaps.serverStopped()
        PhenomenaCeiling.serverStopped()
        StormSightings.serverStopped()
        StormFootprints.serverStopped()
        StrangeGravity.serverStopped()
        Ages.serverStopped()
        ChargedCreatures.serverStopped()
        PhasmiumBlink.serverStopped()
        LightRiding.serverStopped()
    }

    /** An entity entering a server level, freshly spawned or loaded with its chunk. */
    fun entityLoaded(entity: Entity) {
        when (entity) {
            is Painting -> RandomPaintings.loaded(entity)
            is ItemFrame -> LocalMaps.loaded(entity)
        }
        StillCreatures.loaded(entity)
        WrittenCreatures.loaded(entity)
        Dispositions.loaded(entity)
        Wardens.loaded(entity)
    }

    /** An entity leaving a server level, removed or unloaded with its chunk. */
    fun entityUnloaded(entity: Entity) {
        if (entity is ItemFrame) LocalMaps.unloaded(entity)
    }

    /**
     * A chunk loading on the server. The client's own chunks are `ClientSetup.chunkLoaded`'s.
     *
     * Where the wounds are: a wound carries no block entity, so the index is filled by reading each chunk as
     * it loads — see `Wounds`, which dismisses a section off its palette before touching a block. And which
     * of them owe the Age some tearing: a chunk that was away while the Age went on coming apart is brought
     * up to date on the tick, never here — see `Worsening.chunkArrived`.
     */
    fun chunkLoaded(level: ServerLevel, chunk: ChunkAccess) {
        Wounds.stocked(level, chunk)
        SeenConduits.stocked(level, chunk)
        LecternBooks.writeBlanksIn(level, chunk)
        Worsening.chunkArrived(level, chunk.pos)
        Ages.recipeOf(level)?.let { Cataclysms.groundBreaks(level.server, it) }
    }

    /** A chunk unloading on the server. */
    fun chunkUnloaded(level: ServerLevel, at: ChunkPos) {
        Wounds.emptied(level, at)
        SeenConduits.emptied(level, at)
        Worsening.chunkLeft(level, at)
    }

    /**
     * A player joining the server.
     *
     * Nothing here about skies: telling a joining client what each level looks like is Ephemeris' own
     * bookkeeping, and it does it from its own entrypoint.
     */
    fun playerJoined(player: ServerPlayer) {
        // Before anything else, so a newcomer is never asked to read a page from inside a heap of rubble.
        HomeLanding.joined(player)
        PageLearning.tellEverything(player)
        // And a fall through a tear resumes, or ends where the tear no longer does.
        TheFall.resumed(player)
        // And out of an Age whose end struck while they were away.
        AwayForTheEnd.joined(player)
    }

    /** A player arriving in another level, however they came: a book, a portal, a fissure or a command. */
    fun playerChangedLevel(player: ServerPlayer, to: ServerLevel) {
        Services.NETWORK.sendToPlayer(player, TemptationsHerePayload.of(to))
        val arrival = Arrival.at(to) ?: return
        AgeTriggers.ENTERED_AGE.trigger(player, arrival)
        AgeSavedData.get(to.server).visit(to.dimension().identifier())
    }

    /** A player using [entity] with [hand], on either side, before vanilla does — or null to leave it to vanilla. */
    fun entityUsed(player: Player, level: Level, hand: InteractionHand, entity: Entity): InteractionResult? =
        Taming.used(player, level, hand, entity)

    /** A player using a block with [hand], on either side, before the block is asked — or null to leave it to vanilla. */
    fun blockUsed(player: Player, level: Level, hand: InteractionHand, hitResult: BlockHitResult): InteractionResult? =
        BookFinders.placedOnAShelf(player, level, hand, hitResult)

    /** Whether [victim] is to be hurt by [source] at all, asked by each loader before any damage is dealt. */
    fun livingWouldBeHurt(victim: LivingEntity, source: DamageSource): Boolean =
        !ProtectiveSuit.withstands(victim, source)

    /** A creature dying on the server, of [source]. */
    fun livingDied(victim: LivingEntity, source: DamageSource) {
        PlasmaBurst.died(victim, source)
        ChargedCreatures.died(victim)
    }

    /** [player] beginning to see [entity], by each loader's tracking event. */
    fun startedTracking(player: ServerPlayer, entity: Entity) {
        ChargedCreatures.seen(player, entity)
        ArcHover.seen(player, entity)
    }

    /**
     * What [victim] drops as its own death loot, as [drops], in the count its Age's size for it says — a colossal
     * creature leaves more, a minuscule one less. Answers the drops to leave, unchanged where nothing was written.
     */
    fun deathLootDropped(victim: Entity, drops: List<ItemStack>): List<ItemStack> {
        val times = WrittenCreatures.dropsOf(victim) ?: return drops
        return WrittenCreatures.scaled(drops, times, victim.random)
    }

    /** Datapack contents going to [player] — on joining, and to everyone after a `/reload`. */
    fun datapackSynced(player: ServerPlayer) {
        PageLearning.tellTheLexicon(player)
        Services.NETWORK.sendToPlayer(player, MachineCatalogPayload.of(player.level().server))
        Services.NETWORK.sendToPlayer(player, TemptationsHerePayload.of(player.level()))
    }

    /**
     * A player leaving the server.
     *
     * Releases their linking panel's chunk ring: a client that crashes with a book open never sends the
     * close, so without this the ring — and the Age holding it — would stay loaded for the life of the server.
     */
    fun playerLeft(server: MinecraftServer, player: ServerPlayer) {
        PanelViews.forget(server, player)
        PanelMapViews.forget(player)
    }

    /** Vanilla's own odds for TNT, which fire takes almost at once. */

    /** Vanilla's own odds for a dead bush. */
    private const val CATCHES_AS_A_DEAD_BUSH_DOES = 60
    private const val BURNS_AS_A_DEAD_BUSH_DOES = 100
    private const val CATCHES_AS_PLANKS_DO = 5
    private const val BURNS_AS_PLANKS_DO = 20
}
