package co.voik.agesandtheart.client

import co.voik.ephemeris.client.OffscreenLevelRender
import net.minecraft.client.Minecraft

/** Which level a frame is of, for what is drawn over a level with no block or entity to say. */
object LevelBeingDrawn {
    /** Whether it is the level the player is in, as it is in a mirror, rather than another a linking panel looks into. */
    fun isThePlayersOwn(): Boolean = OffscreenLevelRender.levelBeingDrawn() === Minecraft.getInstance().level
}
