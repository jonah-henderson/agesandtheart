package co.voik.agesandtheart.book

import co.voik.agesandtheart.client.BookScreenOpener
import co.voik.agesandtheart.client.LinkTransitOpener
import co.voik.agesandtheart.client.sendToServer
import co.voik.agesandtheart.compat.CarriedStructure
import co.voik.agesandtheart.compat.CarriedStructures
import co.voik.agesandtheart.page.PageLearning
import net.minecraft.core.BlockPos
import net.minecraft.core.RegistryAccess
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.util.ProblemReporter
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.LecternBlock
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.LecternBlockEntity
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo
import net.minecraft.world.level.storage.TagValueInput
import net.minecraft.world.phys.Vec3

/**
 * Books of ours on a lectern or a stand while something carries it ([CarriedStructure]). A book lying open is read and
 * linked from as it would be standing still, and a lectern's is opened and shut. Putting books down, taking them up and
 * working a stand wait until it is set down.
 *
 * What is carried has no block entities, only what each had saved, so one is made from that for as long as it takes to
 * ask it, and saved back where its book has changed.
 */
object CarriedBooks {

    /** An open book looked at: where it is, how it is being looked at, and how far off. */
    private class LookedAt(val on: StructureBlockInfo, val place: Int, val book: ItemStack, val isThePanel: Boolean, val distance: Double)

    /**
     * [player] using the lectern or stand at [at] on [structure], on whichever side asks. Whether there was a book of ours
     * there to use. The client works out what was clicked and says so where it is the panel, since by the time the click
     * reaches the server the structure has moved on.
     */
    fun use(player: Player, structure: CarriedStructure, at: BlockPos): Boolean {
        val level = player.level()
        val used = structure.blocks[at] ?: return false
        if (used.state().block is LecternBlock) {
            val lectern = read(used, level.registryAccess()) as? LecternBlockEntity
            if (lectern == null || !LecternBooks.isOurs(lectern.book)) return false
            val isOpen = LecternOpening.isOpen(used.state())
            val shutsIt = isOpen && player.isSecondaryUseActive && player.mainHandItem.isEmpty
            if (!isOpen || shutsIt) {
                if (!level.isClientSide) turnTheLectern(level, structure, used, lectern, open = !isOpen)
                return true
            }
        }
        val looked = lookedAtBy(player, structure, used) ?: return false
        if (level.isClientSide) {
            val book = BookBeingRead.OnSomethingCarried(structure.carrier.id, looked.on.pos(), looked.place)
            // Guarded so neither screen's class is ever loaded on a dedicated server.
            if (looked.isThePanel) {
                LinkTransitOpener.begin(book)
                sendToServer(LinkFromAnOpenBook(book))
            } else {
                BookScreenOpener.openFromSomethingCarried(looked.book, book)
            }
        } else if (player is ServerPlayer && !looked.isThePanel) {
            PageLearning.study(player, looked.book)
        }
        return true
    }

    /** The book lying open as [book] says, where [viewer] may see its panel, or null. */
    fun openBookSeenBy(viewer: Player, book: BookBeingRead.OnSomethingCarried): ItemStack? {
        val structure = structureOf(viewer.level(), book) ?: return null
        val inTheWorld = structure.toTheWorld(Vec3.atCenterOf(book.pos))
        val isInReach = viewer.position().closerThan(inTheWorld, LecternBooks.PANEL_HELD_WITHIN_BLOCKS + PAST_THE_BLOCK)
        if (!isInReach) return null
        val block = structure.blocks[book.pos] ?: return null
        return openBookOn(block, read(block, viewer.level().registryAccess()), book.place)?.takeIf(LecternBooks::isOurs)
    }

    /** Keeps what linking or looking through [book] stamped onto it, as [stamped] now has it. */
    fun keep(level: Level, book: BookBeingRead.OnSomethingCarried, stamped: ItemStack) {
        val structure = structureOf(level, book) ?: return
        val block = structure.blocks[book.pos] ?: return
        val holder = read(block, level.registryAccess()) ?: return
        val kept = openBookOn(block, holder, book.place) ?: return
        if (ItemStack.isSameItemSameComponents(kept, stamped)) return
        kept.applyComponents(stamped.componentsPatch)
        structure.replace(saved(block, holder, level.registryAccess()), seen = false)
    }

    private fun structureOf(level: Level, book: BookBeingRead.OnSomethingCarried): CarriedStructure? =
        level.getEntity(book.carrierId)?.let(CarriedStructures::carriedBy)

    private fun turnTheLectern(level: Level, structure: CarriedStructure, at: StructureBlockInfo, lectern: LecternBlockEntity, open: Boolean) {
        // Written as it is first opened, as on a lectern standing still.
        if (open && level is ServerLevel) {
            DescriptiveBookItem.writeIfBlank(lectern.book, level)
            LinkingBookItem.clearStrayWriting(lectern.book)
        }
        val turned = at.state().setValue(LecternOpening.BOOK_OPEN, open)
        val saved = saved(at, lectern, level.registryAccess())
        structure.replace(StructureBlockInfo(at.pos(), turned, saved.nbt()), seen = true)
        val where = structure.toTheWorld(Vec3.atCenterOf(at.pos()))
        level.playSound(null, where.x, where.y, where.z, SoundEvents.BOOK_PAGE_TURN, SoundSource.BLOCKS, 1.0f, 1.0f)
    }

    /**
     * The nearest open book [player] is looking at on the lectern or stand [used] is part of. A stand's books may lie on
     * other blocks than the one holding them, so every stand carried is asked, which is only ever done for a click on one.
     */
    private fun lookedAtBy(player: Player, structure: CarriedStructure, used: StructureBlockInfo): LookedAt? {
        val eye = structure.fromTheWorld(player.eyePosition)
        val through = structure.fromTheWorld(player.eyePosition.add(player.getViewVector(1.0f)))
        val registries = player.level().registryAccess()
        val isALectern = used.state().block is LecternBlock
        val asked = if (isALectern) listOf(used) else structure.blocks.values.filter { it.nbt() != null && it.state().block !is LecternBlock }
        return asked.flatMap { block -> openBooksOn(block, read(block, registries)).map { (place, book, pose) -> Triple(block, place to book, pose) } }
            .mapNotNull { (block, placed, pose) ->
                val (place, book) = placed
                val panelPage = LecternBooks.panelPageOf(book) ?: return@mapNotNull null
                val spot = pose.spotLookedAt(BookBinding.of(book), eye, through) ?: return@mapNotNull null
                LookedAt(block, place, book, isThePanel = spot.page == panelPage && spot.withinThePanel, pose.middle.distanceTo(eye))
            }
            .minByOrNull { it.distance }
    }

    private fun openBooksOn(block: StructureBlockInfo, holder: BlockEntity?): List<Triple<Int, ItemStack, OpenBookPose>> = when (holder) {
        is BookStand -> holder.panelCandidates().mapNotNull { place -> holder.openBookAt(place)?.let { Triple(place, it, holder.openBookPose(place)) } }
        is LecternBlockEntity -> openBookOn(block, holder, LECTERNS_PLACE)?.let { book ->
            val middle = Vec3.atLowerCornerOf(block.pos()).add(HALF, LecternBookPlane.CENTRE_HEIGHT, HALF)
            listOf(Triple(LECTERNS_PLACE, book, OpenBookPose(block.state().getValue(LecternBlock.FACING), middle)))
        }.orEmpty()
        else -> emptyList()
    }

    private fun openBookOn(block: StructureBlockInfo, holder: BlockEntity?, place: Int): ItemStack? = when (holder) {
        is BookStand -> holder.openBookAt(place)
        is LecternBlockEntity -> holder.book.takeIf { LecternOpening.isOpen(block.state()) }
        else -> null
    }

    private fun read(block: StructureBlockInfo, registries: RegistryAccess): BlockEntity? {
        val saved = block.nbt() ?: return null
        val made = (block.state().block as? EntityBlock)?.newBlockEntity(block.pos(), block.state()) ?: return null
        if (made !is BookStand && made !is LecternBlockEntity) return null
        made.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, registries, saved))
        return made
    }

    /** [block] with what [holder] now has to save, without the place, which is the structure's to say. */
    private fun saved(block: StructureBlockInfo, holder: BlockEntity, registries: RegistryAccess): StructureBlockInfo {
        val saved = holder.saveWithFullMetadata(registries)
        listOf("x", "y", "z").forEach(saved::remove)
        return StructureBlockInfo(block.pos(), block.state(), saved)
    }

    private const val LECTERNS_PLACE = 0
    private const val HALF = 0.5

    /** A stand's books reach a little way past the block holding them, as [BookStands] allows for. */
    private const val PAST_THE_BLOCK = 24.0
}
