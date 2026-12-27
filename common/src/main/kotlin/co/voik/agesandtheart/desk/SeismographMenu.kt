package co.voik.agesandtheart.desk

import co.voik.agesandtheart.AgeConfig
import co.voik.agesandtheart.age.AgeRecipe
import co.voik.agesandtheart.age.AgeTemplate
import co.voik.agesandtheart.age.Instability
import co.voik.agesandtheart.age.cataclysm.CataclysmKind
import co.voik.agesandtheart.age.cataclysm.Cataclysms
import co.voik.agesandtheart.age.reward.Footing
import co.voik.agesandtheart.age.reward.Tremor
import co.voik.agesandtheart.age.resolution.Resolution
import co.voik.agesandtheart.content.AgeContent
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.MenuProvider
import net.minecraft.world.SimpleMenuProvider
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.ContainerData
import net.minecraft.world.inventory.ContainerLevelAccess
import net.minecraft.world.inventory.SimpleContainerData
import net.minecraft.world.item.ItemStack

/** Opens the seismograph. Everything it shows travels on two synced ints — see [SeismographMenu]. */
fun SeismographMenuProvider(pos: BlockPos): MenuProvider = SimpleMenuProvider(
    { containerId, inventory, player ->
        SeismographMenu(
            containerId,
            inventory,
            ContainerLevelAccess.create(player.level(), pos),
            LiveReading(player as? ServerPlayer, pos),
        )
    },
    Component.translatable("container.agesandtheart.seismograph"),
)

/**
 * The seismograph's screen, which has no slots and two numbers.
 *
 * **A screen of its own rather than a line on the desk's** (Jonah, 2026-09-07), which is the direction the
 * whole upgrade set is moving in: an implement that does something should be the thing you go and look at.
 * The desk stays the place you write, and stops being the place everything is reported.
 *
 * **A `ContainerData` rather than a payload of our own**, which is what makes that cheap: vanilla already
 * syncs a menu's data slots on every broadcast, so the reading follows a writer laying pages at the desk
 * *while the screen is open* with nothing of ours on the wire and nothing to register per loader. It carries
 * which state the ground is in and a bitmask of what the instability bought — in [BOUGHT_SLOTS] pieces, since
 * a data slot crosses the wire as a short.
 */
class SeismographMenu(
    containerId: Int,
    playerInventory: Inventory,
    private val access: ContainerLevelAccess,
    private val reading: ContainerData,
) : AbstractContainerMenu(AgeContent.SEISMOGRAPH_MENU, containerId) {

    constructor(containerId: Int, playerInventory: Inventory, access: ContainerLevelAccess) :
        this(containerId, playerInventory, access, SimpleContainerData(READINGS))

    init {
        addDataSlots(reading)
    }

    /** Which state the ground is in — a `Footing` ordinal. */
    val footing: Int get() = reading.get(FOOTING)

    /** What the instability bought, as a bitmask over `Manifestation.entries`. */
    val bought: Int get() = (0..<BOUGHT_SLOTS).fold(NOTHING) { mask, slot -> mask or joined(reading.get(BOUGHT + slot), slot) }

    /**
     * **What it is reading**, which is what decides the calm wording rather than a second opinion about it.
     *
     * The four cases say four different things when nothing is wrong, and they are genuinely different
     * things to say: a sentence that buys nothing has no instability *yet*, a desk with a bare surface has
     * nothing to read at all, an ordinary world was never written, and a stable Age was written well.
     */
    val source: ReadingSource get() = ReadingSource.ofOrdinal(reading.get(SOURCE))

    /** The end the Age has coming, or null where none is: a `CataclysmKind` ordinal, one past, so nought is none. */
    val end: CataclysmKind? get() = CataclysmKind.entries.getOrNull(reading.get(END) - 1)

    /** No slots at all, so nothing can be moved into or out of this. */
    override fun quickMoveStack(player: Player, index: Int): ItemStack = ItemStack.EMPTY

    override fun stillValid(player: Player): Boolean =
        stillValid(access, player, AgeContent.SEISMOGRAPH_BLOCK)

    companion object {
        const val FOOTING = 0
        const val BOUGHT = 1

        /**
         * How many slots the bitmask takes, at [BITS_A_SLOT] each. A slot is synced as a short, so a mask in one
         * lost every manifestation past the sixteenth and read the sixteenth as all of them.
         */
        const val BOUGHT_SLOTS = 2
        const val SOURCE = BOUGHT + BOUGHT_SLOTS
        const val END = SOURCE + 1
        const val READINGS = END + 1

        /** A short's bits, short of its sign. */
        const val BITS_A_SLOT = 15
        private const val PIECE = (1 shl BITS_A_SLOT) - 1
        private const val NOTHING = 0

        /** The [slot]th piece of [mask], as a data slot carries it. */
        fun piece(mask: Int, slot: Int): Int = (mask ushr (slot * BITS_A_SLOT)) and PIECE

        /** A [piece] put back where it came from in the mask. */
        fun joined(piece: Int, slot: Int): Int = (piece and PIECE) shl (slot * BITS_A_SLOT)
    }
}

/**
 * What the seismograph currently says — see [InstrumentReading] for when it is worked out and what from.
 *
 * With no desk in the room it reads **the world it is standing in**, so an instrument on a shelf at home
 * says the place is perfectly stable, and one carried into a torn Age says what is wrong with it.
 */
private class LiveReading(player: ServerPlayer?, pos: BlockPos) : InstrumentReading<Tremor>(player, pos) {

    private var footing = Footing.STABLE.ordinal
    private var bought = NOTHING_BOUGHT
    private var end = NO_END

    override fun getCount(): Int = SeismographMenu.READINGS

    override fun get(index: Int): Int {
        settle()
        return when (index) {
            SeismographMenu.FOOTING -> footing
            in SeismographMenu.BOUGHT..<SeismographMenu.SOURCE -> SeismographMenu.piece(bought, index - SeismographMenu.BOUGHT)
            SeismographMenu.END -> end
            else -> source.ordinal
        }
    }

    override fun ofTheSentence(writer: ServerPlayer, resolved: Resolution): Tremor =
        Tremor.of(writer.level().server, resolved.instability.chargedUnder(AgeConfig.instabilityMode.get()), writer.writingSeed, resolved.composition, resolved.template)

    override fun ofAnIdleDesk(writer: ServerPlayer): Tremor =
        Tremor.of(writer.level().server, Instability.NONE, writer.writingSeed, composition = null, AgeTemplate.ORDINARY)

    /**
     * What the world the instrument is standing in is doing.
     *
     * **Read off the Age's own recipe**, so it is the same instability the generator built the place from
     * rather than a second opinion about it — and an ordinary world, which was never written, is exactly
     * what [Instability.NONE] describes. Its end is the one actually coming, until it strikes.
     */
    override fun ofTheWorld(writer: ServerPlayer, recipe: AgeRecipe?): Tremor {
        val server = writer.level().server
        val tremor = Tremor.of(
            server,
            recipe?.charged ?: Instability.NONE,
            recipe?.seed ?: writer.writingSeed,
            recipe?.composition,
            recipe?.template ?: AgeTemplate.ORDINARY,
        )
        val doom = recipe?.let { Cataclysms.of(server, it) }
        val stillComing = doom?.takeUnless { it.hasStruckBy(server.overworld().gameTime) }
        return tremor.withEnd(stillComing?.kind)
    }

    override fun record(reading: Tremor) {
        footing = reading.footing.ordinal
        bought = reading.manifests.fold(NOTHING_BOUGHT) { mask, it -> mask or (1 shl it.ordinal) }
        end = reading.end?.let { it.ordinal + 1 } ?: NO_END
    }

    private companion object {
        const val NOTHING_BOUGHT = 0
        const val NO_END = 0
    }
}
