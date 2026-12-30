package co.voik.agesandtheart.client

import co.voik.agesandtheart.compat.CreateLevels
import co.voik.agesandtheart.client.mirror.MirrorReflection
import co.voik.agesandtheart.client.sound.SkySounds
import co.voik.agesandtheart.age.consequence.SpinningCompasses
import co.voik.agesandtheart.age.consequence.TemptationsHere
import co.voik.ephemeris.client.RecolouredRenderTypes
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import co.voik.agesandtheart.age.consequence.StrangeGravity
import co.voik.agesandtheart.age.consequence.Wounds
import co.voik.agesandtheart.client.light.ColouredLightField
import co.voik.agesandtheart.client.light.DeepLights
import co.voik.agesandtheart.client.light.TintedLights
import co.voik.agesandtheart.client.panel.BookMaps
import co.voik.agesandtheart.client.panel.OpenBookPanels
import co.voik.agesandtheart.client.panel.LinkingPanel
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.chunk.ChunkAccess

/**
 * What the client does on each event, invoked by each loader's client entrypoint — the client's twin of
 * `CommonSetup`, and only ever reached from a client entrypoint.
 */
object ClientSetup {

    /** The end of every client tick. */
    fun clientTick(minecraft: Minecraft) {
        // Create, where it is installed, is told of a level the player has left.
        CreateLevels.clientTick(minecraft.level, minecraft.singleplayerServer)
        // A blizzard's snow, and the wind it shares with a gale: a gust comes and goes between two payloads.
        Storms.blow(minecraft)
        Gales.blow(minecraft)
        Gales.blowOverThePanel(minecraft)
        Gales.push(minecraft)
        // A tornado's winds on the player and the signs of them, which move with it every tick.
        Tornadoes.blow(minecraft)
        // Every loop the sky makes, each re-asked as the player walks in and out of shelter.
        SkySounds.hear(minecraft)
        // A deluge's splashes and roar, both of which want re-asking as a player moves under cover.
        Downpours.pour(minecraft)
        // The spray a meteor throws up coming down in water, which goes on for a few ticks.
        MeteorSplashes.tick(minecraft)
        // An asteroid's end: what is heard of it, and the ash.
        Impacts.tick(minecraft)
        // A lure is drawn about its cluster rather than by each block, so it rides the tick as well.
        LureLooks.pulse(minecraft)
        // Which lectern's panel this client shows, since a lectern has no screen to tick it as a book's does.
        OpenBookPanels.tick(minecraft)
        // Or where panels are maps, every open book's map at once.
        BookMaps.tick(minecraft)
        // And a link in transit, which ends once the player has arrived.
        LinkTransit.tick(minecraft)
        // Whether a tear is being fallen through, settled once here rather than per fissure per frame.
        StarFissureVeil.tick(minecraft)
        // Waves on a palm beach: the shore is found and the foam laid on the client, and nowhere else.
        Surf.tick(minecraft)
        StrangeMotes.tick(minecraft)
        // Our post effects: the haze over a plasma sea or under a burning sky, and an asteroid's flash.
        ScreenEffects.tick(minecraft)
        // A flash bomb's dazzle, whose afterimage is the frame it arrived on.
        DazzledView.tick(minecraft)
        // A worn grindstone's cracks, which the client forgets unless they are drawn again.
        WornGrindstones.tick(minecraft)
        // The coloured light floods block changes moved this tick, each redone once.
        ColouredLightField.refloodTheMoved(minecraft)
        // A blink being aimed, its landing found again each tick, and asked for once the key is let go; with all that is
        // seen of it, and of anybody else's.
        BlinkAiming.tick(minecraft)
        // Arc crystal boots' sparks, and the sinking and the fall at the edge of what holds the wearer up.
        ArcHoverLooks.tick(minecraft)
        // The view of whoever rides light, turning with them.
        ViewInLight.tick(minecraft)
        // The beta's word on what this version changed, once per installation after an update.
        ChangelogNotice.tick(minecraft)
    }

    /**
     * A chunk arriving on the client. Each index here is filled by reading the chunk as it arrives, and
     * each dismisses a section off its palette before touching a block.
     */
    fun chunkLoaded(level: ClientLevel, chunk: ChunkAccess) {
        // Where the wounds are, on this side too — the corruption gradient asks many times a frame and
        // `WoundField` draws straight out of it.
        Wounds.stocked(level, chunk)
        FissureField.stocked(level, chunk)
        // The coloured-light index.
        TintedLights.stocked(level, chunk)
        // And what can be seen from across an abyss — the same index shape, for the same reason.
        DeepLights.stocked(level, chunk)
        WornGrindstones.stocked(level, chunk)
    }

    /** A chunk leaving the client. */
    fun chunkUnloaded(level: ClientLevel, at: ChunkPos) {
        Wounds.emptied(level, at)
        FissureField.emptied(level, at)
        LightInConduits.emptied(level, at)
        TintedLights.emptied(level, at)
        DeepLights.emptied(level, at)
        WornGrindstones.emptied(level, at)
    }

    /** Leaving a server. What these hold is keyed on that server's ids, which mean nothing on the next, and an Age id can be reused. */
    /** A container screen laid out: a notebook in it scrolls as a bundle does. Called by each loader's screen-init event. */
    fun screenInitialised(screen: Screen) {
        if (screen is AbstractContainerScreen<*>) screen.addItemSlotMouseAction(NotebookMouseActions())
    }

    fun disconnected() {
        BlinkAiming.forget()
        ArcHoverLooks.forget()
        MirrorReflection.forget()
        DazzledView.forget()
        KnownWords.forgetAll()
        Surf.forget()
        StrangeMotes.forget()
        MeteorSplashes.forget()
        MeteorSky.forget()
        TornSky.forget()
        Impacts.forget()
        StrangeGravity.disconnected()
        SpinningCompasses.disconnected()
        KnownMachineRecipes.forget()
        TemptationsHere.forget()
        ChargedCreaturesSeen.forget()
        DeskModel.forget()
        Wounds.forget()
        FissureField.forget()
        LightInConduits.forget()
        TintedLights.forget()
        DeepLights.forget()
        WornGrindstones.forget()
        RecolouredRenderTypes.forget()
        // A book open when the connection drops never reaches `Screen.removed`, so its preview level and
        // renderer would outlive the connection that fed them.
        LinkingPanel.forget()
        BookMaps.forget()
        LinkTransit.forget()
        Storms.forget()
        Fogs.forget()
        Gales.forget()
        SkySounds.forget()
        Tornadoes.forget()
        Downpours.forget()
        StarFissureVeil.forget()
    }
}
