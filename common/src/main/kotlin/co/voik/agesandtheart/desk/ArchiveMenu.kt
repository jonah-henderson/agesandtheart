package co.voik.agesandtheart.desk

import co.voik.agesandtheart.age.word.Vocabulary
import net.minecraft.util.Prediction
import co.voik.agesandtheart.age.word.learnedWords
import co.voik.agesandtheart.content.AgeContent
import co.voik.agesandtheart.page.PageLearning
import co.voik.agesandtheart.platform.Services
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.SimpleMenuProvider
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.ContainerLevelAccess
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack
import java.util.Optional

/**
 * An archive's screen: the player's inventory in real slots, the pages on [ArchiveSyncPayload].
 *
 * The pages have no slot shape — an unbounded count per word — so they travel as a payload, sent whenever
 * they differ from what this viewer was last sent. Checked on every broadcast rather than on each action,
 * because a hopper or a second writer changes an archive with nobody's screen having asked.
 */
class ArchiveMenu(
    containerId: Int,
    val playerInventory: Inventory,
    private val access: ContainerLevelAccess,
) : AbstractContainerMenu(AgeContent.ARCHIVE_MENU, containerId) {

    /** Set on the server when the menu is opened; the client's copy has nobody to send to. */
    var viewer: ServerPlayer? = null
        private set

    private var lastSent: PageArchive? = null

    private var hasForgottenGoneWords = false

    /** What the viewer knew when their prices were last sent; the prices only change when that does. */
    private var pricedFor: Int? = null

    private var lastSaid: ArchiveStockPayload? = null
    private var stockSent = false
    private var ticksSinceDeskScan = DESK_SCAN_TICKS

    init {
        for (row in 0 until INVENTORY_ROWS) {
            for (column in 0 until INVENTORY_COLUMNS) {
                addSlot(
                    Slot(
                        playerInventory,
                        column + row * INVENTORY_COLUMNS + INVENTORY_COLUMNS,
                        INVENTORY_X + column * SLOT,
                        INVENTORY_Y + row * SLOT,
                    ),
                )
            }
        }
        for (column in 0 until INVENTORY_COLUMNS) {
            addSlot(Slot(playerInventory, column, INVENTORY_X + column * SLOT, HOTBAR_Y))
        }
    }

    fun archiveOf(): ArchiveBlockEntity? =
        access.evaluate(
            { level, pos -> Optional.ofNullable(level.getBlockEntity(pos) as? ArchiveBlockEntity) },
            Optional.empty(),
        ).orElse(null)

    /** Shift-clicking a page or a notebook files it; anything else stays where it is. */
    override fun quickMoveStack(player: Player, index: Int): ItemStack {
        val slot = slots.getOrNull(index) ?: return ItemStack.EMPTY
        if (!slot.hasItem() || player !is ServerPlayer) return ItemStack.EMPTY
        val archive = archiveOf() ?: return ItemStack.EMPTY
        val moved = slot.item
        val result = ArchiveIntake.offer(archive, moved)
        if (!result.took) return ItemStack.EMPTY
        slot.setByPlayer(result.remainder)
        if (!result.returned.isEmpty) player.inventory.placeItemBackInInventory(result.returned, Prediction.SERVER_ONLY)
        // Nothing more to move: returning the stack would have vanilla ask again for the same slot.
        return ItemStack.EMPTY
    }

    override fun clickMenuButton(player: Player, id: Int): Boolean {
        if (id != TAKE_ALL || player !is ServerPlayer) return false
        val archive = archiveOf() ?: return false
        return ArchiveCommands.takeAllIntoANotebook(player, archive)
    }

    override fun broadcastChanges() {
        super.broadcastChanges()
        val viewer = viewer ?: return
        val archive = archiveOf() ?: return
        if (!hasForgottenGoneWords) {
            archive.forgetGoneWords(Vocabulary.of(viewer.level().server))
            hasForgottenGoneWords = true
        }
        sendPagesIfChanged(viewer, archive.pages)
        sendWritingIfChanged(viewer, archive)
    }

    private fun sendPagesIfChanged(viewer: ServerPlayer, pages: PageArchive) {
        if (pages == lastSent) return
        lastSent = pages
        // Opening the archive is reading it (design §4.5), and so is watching a page arrive in it.
        PageLearning.teach(viewer, pages.words)
        Services.NETWORK.sendToPlayer(viewer, ArchiveSyncPayload(pages))
    }

    /**
     * What writing a page here would cost and what could pay for it, each sent when it differs from the last.
     *
     * The prices are the heavy half and move only when the viewer learns something. The desk is looked for
     * a few times a second rather than every tick, and its stock is compared every time so that a writer
     * using the desk elsewhere is seen at once.
     */
    private fun sendWritingIfChanged(viewer: ServerPlayer, archive: ArchiveBlockEntity) {
        val level = archive.level ?: return
        val server = level.server ?: return
        val known = viewer.learnedWords.words
        val signature = known.size * PRICE_SIGNATURE_SPREAD + known.hashCode()
        if (signature != pricedFor) {
            pricedFor = signature
            Services.NETWORK.sendToPlayer(viewer, ArchivePricesPayload(ArchiveWriting.pricesFor(viewer)))
        }
        if (++ticksSinceDeskScan >= DESK_SCAN_TICKS) {
            ticksSinceDeskScan = 0
            val reach = WritersDesk.of(server).radius
            val desk = ArchiveWriting.closestDesk(level, archive.blockPos, reach)
            val stock = desk?.let(ArchiveWriting::stockOf)
            val showsWhereWordsApply = desk?.capabilities(WritersDesk.of(server))?.capabilities?.contains(DeskCapability.WORD_REACH) == true
            val said = ArchiveStockPayload(stock, showsWhereWordsApply)
            if (!stockSent || said != lastSaid) {
                stockSent = true
                lastSaid = said
                Services.NETWORK.sendToPlayer(viewer, said)
            }
        }
    }

    override fun stillValid(player: Player): Boolean = stillValid(access, player, AgeContent.ARCHIVE_BLOCK)

    companion object {
        /** The button that moves every page into a notebook the player carries. */
        const val TAKE_ALL = 0

        /** How often, in ticks, the room is searched for a desk. */
        private const val DESK_SCAN_TICKS = 5

        private const val PRICE_SIGNATURE_SPREAD = 31

        const val PANEL_WIDTH = 176
        const val PANEL_HEIGHT = 222
        const val SLOT = 18
        const val INVENTORY_COLUMNS = 9
        const val INVENTORY_ROWS = 3
        const val INVENTORY_X = 8

        /** The distance a chest leaves below its inventory's first row, so this reads like every container. */
        const val INVENTORY_Y = PANEL_HEIGHT - 83
        const val HOTBAR_DROP = INVENTORY_ROWS * SLOT + 4
        const val HOTBAR_Y = INVENTORY_Y + HOTBAR_DROP
        const val INVENTORY_LABEL_Y = INVENTORY_Y - 11

        fun open(player: ServerPlayer, archive: ArchiveBlockEntity) {
            val level = archive.level ?: return
            player.openMenu(
                SimpleMenuProvider(
                    { containerId, inventory, _ ->
                        ArchiveMenu(containerId, inventory, ContainerLevelAccess.create(level, archive.blockPos))
                            .also { it.viewer = player }
                    },
                    Component.translatable("container.agesandtheart.archive"),
                ),
            )
        }
    }
}
