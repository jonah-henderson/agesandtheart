package co.voik.agesandtheart.book

import co.voik.agesandtheart.Constants
import co.voik.agesandtheart.advancement.AgeTriggers
import co.voik.agesandtheart.advancement.Link
import co.voik.agesandtheart.advancement.LinkedInto
import co.voik.agesandtheart.advancement.LinkedWith
import co.voik.agesandtheart.age.AgeSavedData
import co.voik.agesandtheart.generation.Ages
import co.voik.agesandtheart.content.AgeComponents
import co.voik.agesandtheart.content.AgeContent
import co.voik.agesandtheart.location
import co.voik.agesandtheart.platform.Services
import co.voik.ephemeris.sky.LevelAppearance
import io.netty.buffer.ByteBuf
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.Identifier
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level

/**
 * "Take me there" — the click on a book's linking panel.
 *
 * Carries only which hand held the book, because everything else is on the server already and a payload
 * naming an Age would be a request to go anywhere at all.
 */
data class LinkRequest(val hand: InteractionHand) : CustomPacketPayload {

    override fun type(): CustomPacketPayload.Type<LinkRequest> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<LinkRequest> = CustomPacketPayload.Type(
            Identifier.fromNamespaceAndPath(Constants.MOD_ID, "link"),
        )

        val STREAM_CODEC: StreamCodec<ByteBuf, LinkRequest> =
            ByteBufCodecs.idMapper({ LinkRequest(InteractionHand.entries[it]) }, { it.hand.ordinal })
    }
}

/**
 * "Take me there", from the panel of a book lying open — on a lectern, or on a stand of ours — clicked in the book's
 * screen (Jonah, 2026-11-19), as a hand's is. The book stays where it lies. Checked on the server as a panel is: a book
 * of ours, lying open, in reach of the player asking.
 */
data class LinkFromAnOpenBook(val book: BookBeingRead) : CustomPacketPayload {

    override fun type(): CustomPacketPayload.Type<LinkFromAnOpenBook> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<LinkFromAnOpenBook> = CustomPacketPayload.Type(
            Identifier.fromNamespaceAndPath(Constants.MOD_ID, "link_from_an_open_book"),
        )

        val STREAM_CODEC: StreamCodec<ByteBuf, LinkFromAnOpenBook> =
            BookBeingRead.STREAM_CODEC.map(::LinkFromAnOpenBook, LinkFromAnOpenBook::book)

        fun handle(player: ServerPlayer, request: LinkFromAnOpenBook) {
            val level = player.level()
            fun kept(at: BlockPos) = level.getBlockEntity(at)?.setChanged()
            val (stack, keep) = when (val book = request.book) {
                is BookBeingRead.OnALectern -> LecternBooks.openBookSeenBy(player, book.pos) to { _: ItemStack -> kept(book.pos) }
                is BookBeingRead.OnAStand -> BookStands.openBookSeenBy(player, book.pos, book.place) to { _: ItemStack -> kept(book.pos) }
                is BookBeingRead.OnSomethingCarried ->
                    CarriedBooks.openBookSeenBy(player, book) to { stamped: ItemStack -> CarriedBooks.keep(level, book, stamped) }
                else -> null to { _: ItemStack -> }
            }
            // A descriptive book is stamped with its Age the first time it links, and whatever holds it keeps the stamp.
            if (stack != null && Linking.go(player, level, stack)) keep(stack) else Linking.endedWithoutGoing(player)
        }
    }
}

/**
 * Linking: the act the whole mod is built around.
 *
 * **The book does not travel.** From a hand it is spent to the spot you were standing on, which is what
 * makes going somewhere a decision rather than a door — link away with no way back and you are stranded
 * until you find a star fissure (design §7.8), and that is intended. From a lectern it stays on the
 * lectern, which is what a lectern is for (§7.8.2).
 */
object Linking {

    fun handle(player: ServerPlayer, request: LinkRequest) {
        val level = player.level()
        val stack = player.getItemInHand(request.hand)
        val went = LecternBooks.isOurs(stack) && link(player, level, stack, request.hand)
        if (!went) endedWithoutGoing(player)
    }

    /** Tells [player]'s client that a link it is showing in transit is not going to happen. */
    fun endedWithoutGoing(player: ServerPlayer) = Services.NETWORK.sendToPlayer(player, LinkEnded)

    /** Goes through the book in [hand] and spends it to the spot [player] stood on, answering whether they went. */
    fun link(player: ServerPlayer, level: ServerLevel, stack: ItemStack, hand: InteractionHand): Boolean {
        // Taken before going, which moves the player — otherwise the book would come to rest in the world
        // they went to. The book itself is copied after, so it carries whatever going stamped onto it.
        val leftAt = player.position().add(0.0, player.eyeHeight - HAND_BELOW_THE_EYES, 0.0)
        val facing = player.yRot
        if (!go(player, level, stack)) return false
        val left = stack.copy()
        player.setItemInHand(hand, ItemStack.EMPTY)
        BookEntity.leaveBehind(level, leftAt, facing, left)
        Constants.LOG.debug("{} linked, book left at {}", player.gameProfile.name, leftAt)
        return true
    }

    /**
     * Takes [player] wherever [stack] leads and leaves the stack where it was, answering whether they went.
     * What becomes of the book afterwards is the caller's: spent from a hand, kept by a lectern.
     */
    fun go(player: ServerPlayer, level: ServerLevel, stack: ItemStack): Boolean {
        // Asked before going: arriving marks the Age visited, and it does so inside the teleport.
        val firstVisit = destinationOf(stack)?.let { !AgeSavedData.get(level.server).hasBeenVisited(it) } ?: true
        // Broken books lead nowhere: an Age that has ended takes nobody in (design §5.3 "The cataclysm").
        if (EndedAges.leadsToAnEndedAge(level.server, stack)) return refuse(player, "age_ended")
        val went = when {
            stack.item === AgeContent.DESCRIPTIVE_BOOK -> goToTheAge(player, level, stack)
            stack.item === AgeContent.LINKING_BOOK -> goToThePlace(player, level, stack)
            else -> false
        }
        if (went) AgeTriggers.LINKED.trigger(player, linkAsLanded(player, stack, firstVisit))
        return went
    }

    /** The world [stack] leads to, or null for a descriptive book whose Age has not been made yet. */
    private fun destinationOf(stack: ItemStack): Identifier? =
        stack.get(AgeComponents.AGE_ID) ?: stack.get(AgeComponents.LINK_TARGET)?.dimension?.identifier()

    /** The link [player] has just made through [stack], read where they landed. */
    private fun linkAsLanded(player: ServerPlayer, stack: ItemStack, firstVisit: Boolean): Link {
        val arrivedIn = player.level()
        val into = when {
            Ages.recipeOf(arrivedIn) != null -> LinkedInto.AN_AGE
            arrivedIn.dimension() == Level.OVERWORLD -> LinkedInto.THE_OVERWORLD
            else -> LinkedInto.ELSEWHERE
        }
        val with = if (stack.item === AgeContent.LINKING_BOOK) LinkedWith.LINKING_BOOK else LinkedWith.DESCRIPTIVE_BOOK
        val carriesALinkingBook = player.inventory.nonEquipmentItems.any { it.item === AgeContent.LINKING_BOOK }
        return Link(into, with, carriesALinkingBook, firstVisit = into == LinkedInto.AN_AGE && firstVisit)
    }

    private fun goToTheAge(player: ServerPlayer, level: ServerLevel, stack: ItemStack): Boolean {
        // **A book is a door to somewhere else.** Carry one into the Age it describes — through a linking
        // book, say — and using it would spend the book on the room you are already standing in, which is
        // the same claim `goToThePlace` refuses and for the same reason.
        if (stack.get(AgeComponents.AGE_ID) == level.dimension().identifier()) return refuse(player, "same_world")
        // `BookAge` and not a second copy of this: the linking panel opens the same Age from the same
        // stack, and a book that previewed one world and sent you to another would be the worst fault
        // this could have.
        val isStillBeingRenamed = stack.get(AgeComponents.AGE_ID)?.let(AgeSavedData.get(level.server)::isReserved) == true
        if (isStillBeingRenamed) return refuse(player, "still_settling")
        val age = BookAge.of(level.server, stack) ?: return refuse(player, "failed")
        Ages.teleport(player, age)
        val called = stack.get(AgeComponents.BOOK_TITLE) ?: age.dimension().identifier().path
        player.sendSystemMessage(Component.translatable("book.agesandtheart.linked", called), true)
        return true
    }

    private fun goToThePlace(player: ServerPlayer, level: ServerLevel, stack: ItemStack): Boolean {
        val target = stack.get(AgeComponents.LINK_TARGET) ?: return refuse(player, "no_destination")
        // Linking is travel *between* worlds. A book that moves you within one is not a linking book —
        // which is both the lore and, incidentally, what stops this being an overland taxi.
        if (target.dimension == level.dimension()) return refuse(player, "same_world")
        // A missing destination is an Age that was collected while this book survived, so the book puts
        // it back — same terrain, deterministically, and empty of whatever was built in it. Only a
        // vanilla dimension can still be genuinely unreachable, and none of those is ours to restore.
        val destination = destinationOf(target, level.server) ?: return refuse(player, "no_destination")
        // Before the move, not after: one stream carries both, so a sky sent first cannot arrive late.
        LevelAppearance.expecting(player, destination.dimension())
        player.teleportTo(
            destination,
            target.position.x,
            target.position.y,
            target.position.z,
            emptySet(),
            target.yaw,
            player.xRot,
            true,
        )
        player.sendSystemMessage(Component.translatable("book.agesandtheart.linked", target.name), true)
        return true
    }

    /**
     * The world [target] is in, put back first if it is an Age that was collected while the book survived.
     * Shared with the panel, so what a book shows and where it sends you are one place.
     */
    fun destinationOf(target: LinkTarget, server: MinecraftServer): ServerLevel? =
        server.getLevel(target.dimension) ?: restore(target, server)

    /** Puts back an Age a linking book outlived, or null where there is nothing to put back. */
    private fun restore(target: LinkTarget, server: MinecraftServer): ServerLevel? {
        val recipe = target.recipe ?: return null
        Constants.LOG.info("Restoring '{}' from a linking book that outlived it", target.dimension.identifier())
        return Ages.ensure(server, target.dimension.identifier(), recipe)
    }

    private fun refuse(player: ServerPlayer, reason: String): Boolean {
        player.sendSystemMessage(Component.translatable("book.agesandtheart.$reason"), true)
        endedWithoutGoing(player)
        return false
    }

    /** Where a dropped book leaves the hand, as vanilla drops an item: this far below the eyes. */
    private const val HAND_BELOW_THE_EYES = 0.3
}

/** A link a client is showing in transit, ended without going: refused, or the book gone from the hand. */
object LinkEnded : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<LinkEnded> = TYPE

    /** An `object` for `StreamCodec.unit`, as `PanelCloseRequest` is. */
    val TYPE: CustomPacketPayload.Type<LinkEnded> = CustomPacketPayload.Type("link_ended".location())

    val STREAM_CODEC: StreamCodec<ByteBuf, LinkEnded> = StreamCodec.unit(LinkEnded)
}
