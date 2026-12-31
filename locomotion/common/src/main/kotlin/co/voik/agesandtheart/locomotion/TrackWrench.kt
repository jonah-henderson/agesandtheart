package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.Aim
import co.voik.agesandtheart.locomotion.body.BogeyBlock
import co.voik.agesandtheart.locomotion.body.WideBogeyBlock
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.LinkRefusal
import co.voik.agesandtheart.locomotion.track.StopSettings
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import co.voik.agesandtheart.platform.Services
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.GlobalPos
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.component.TooltipDisplay
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.Property
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.max
import java.util.function.Consumer

/**
 * What one use of the track wrench would do, worked out the same on the client, for its hint, and on the server, which does
 * it; or why it would do nothing.
 */
sealed interface WrenchUse {
    data class StartTransfer(val anchor: BlockPos) : WrenchUse
    data class LayTransfer(val from: BlockPos, val to: BlockPos) : WrenchUse
    data object CancelTransfer : WrenchUse
    data class SetWay(val link: Link, val toward: BlockPos?, val isFirstSet: Boolean, val at: Vec3) : WrenchUse
    data class OpenSettings(val anchor: BlockPos, val kind: AnchorKind?) : WrenchUse
    data class ChangeBogeyLook(val bogey: BlockPos, val to: Gauge, val partner: Direction?) : WrenchUse
    data class Refused(val key: String, val about: List<Any> = emptyList()) : WrenchUse

    /** What its hint says. */
    val hint: MutableComponent get() = when (this) {
        is StartTransfer -> TrackWrench.message("hint.start_transfer")
        is LayTransfer -> TrackWrench.message("hint.lay_transfer")
        is CancelTransfer -> TrackWrench.message("hint.cancel_transfer")
        is SetWay -> TrackWrench.message(
            when {
                toward == null -> "hint.both_ways"
                isFirstSet -> "hint.one_way"
                else -> "hint.turn_way"
            },
        )
        is OpenSettings -> TrackWrench.message(
            when (kind) {
                AnchorKind.DOCK -> "hint.open_dock"
                AnchorKind.HOLDING_DOCK -> "hint.open_holding_dock"
                AnchorKind.PLAIN, null -> "hint.open_anchor"
            },
        )
        is ChangeBogeyLook -> TrackWrench.message("hint.bogey_look")
        is Refused -> TrackItem.message(key, *about.toTypedArray())
    }

    val isRefused: Boolean get() = this is Refused
}

/**
 * The tool for what is set on track and never used up, going by what it is used on: a span's way is set, an anchor's screen
 * is opened, and a bogey put off the track is given the next gauge's look. Sneaking, it begins a transfer at an anchor that ends
 * a run of track, and lays it to the next anchor it is used on; sneaking again anywhere lets go of one begun.
 */
class TrackWrenchItem(properties: Properties) : Item(properties) {

    override fun appendHoverText(
        stack: ItemStack,
        context: Item.TooltipContext,
        display: TooltipDisplay,
        lines: Consumer<Component>,
        flag: TooltipFlag,
    ) {
        super.appendHoverText(stack, context, display, lines, flag)
        lines.accept(TrackWrench.message("tooltip", TrackWrench.SNEAK, TrackWrench.USE).withStyle(ChatFormatting.GRAY))
    }

    override fun useOn(context: UseOnContext): InteractionResult {
        val player = context.player ?: return InteractionResult.PASS
        return usedBy(player, context.level, context.itemInHand, BlockReached(context.clickedPos, context.clickLocation.distanceTo(player.eyePosition)))
    }

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResult =
        usedBy(player, level, player.getItemInHand(hand), reached = null)

    private fun usedBy(player: Player, level: Level, stack: ItemStack, reached: BlockReached?): InteractionResult {
        val network = if (level is ServerLevel) Tracks.of(level).network else LinesSeen.networkIn(level)
        val use = TrackWrench.useOf(stack, level, network, Aim.of(player), reached, player.isSecondaryUseActive) ?: return InteractionResult.PASS
        if (level is ServerLevel && player is ServerPlayer) TrackWrench.make(use, stack, player, level)
        return InteractionResult.SUCCESS
    }
}

object TrackWrench {
    fun message(what: String, vararg about: Any): MutableComponent = Component.translatable("wrench.${Locomotion.MOD_ID}.$what", *about)

    /** The keys that sneak and use, as the player has them. */
    val SNEAK: Component = Component.keybind("key.sneak")
    val USE: Component = Component.keybind("key.use")

    /** The name of the key that squares the ends of laid track to the world, as `TrackKeys` maps it. */
    private const val SQUARE_TO_THE_WORLD_KEY = "key.${Locomotion.MOD_ID}.square_to_the_world"

    /** How near level and along the grid, or upright, an anchor's aim must be for it to count as squared to the world. */
    private const val SQUARE_WITHIN = 1.0e-3

    /** The wrench [player] holds, in either hand, if any. */
    fun heldBy(player: Player): ItemStack? = InteractionHand.entries.map(player::getItemInHand).firstOrNull { it.item is TrackWrenchItem }

    /** The anchor in [level] that [stack] has begun a transfer at, if any. */
    fun transferFrom(stack: ItemStack, level: Level): BlockPos? =
        stack.get(LocomotionContent.TRANSFER_FROM)?.takeIf { it.dimension() == level.dimension() }?.pos()

    /**
     * What using [stack] would do, as [aim] meets the track in [level] on [network], where its player [isSneaking] or not: on the
     * anchor [reached] where that is one, and otherwise on the span aimed at nearer than the block reached; null where it would
     * do nothing.
     */
    fun useOf(stack: ItemStack, level: Level, network: TrackNetwork, aim: Aim, reached: BlockReached?, isSneaking: Boolean): WrenchUse? {
        val from = transferFrom(stack, level)
        if (from != null && isSneaking) return WrenchUse.CancelTransfer
        val clicked = reached?.cell
        if (clicked != null) bogeyLookUse(level, clicked, network)?.let { return it }
        val anchor = clicked?.takeIf { TrackItem.isAnAnchor(level, it) }
        return when {
            from != null -> anchor?.let { finishingUse(from, it, network) }
            anchor == null -> wayUse(network, level, aim, reached)
            isSneaking -> startingUse(anchor, network) ?: settingsUse(anchor, level)
            else -> settingsUse(anchor, level)
        }
    }

    private fun settingsUse(anchor: BlockPos, level: Level) = WrenchUse.OpenSettings(anchor, AnchorKind.of(level.getBlockState(anchor)))

    private fun finishingUse(from: BlockPos, anchor: BlockPos, network: TrackNetwork): WrenchUse? {
        if (from == anchor) return WrenchUse.CancelTransfer
        return when (val laid = network.transferred(from, anchor)) {
            is TrackNetwork.Result.Done -> WrenchUse.LayTransfer(from, anchor)
            is TrackNetwork.Result.Refused -> refused(laid.why)
        }
    }

    private fun startingUse(anchor: BlockPos, network: TrackNetwork): WrenchUse? {
        val refusal = network.transferRefusalAt(anchor) ?: return WrenchUse.StartTransfer(anchor)
        return refused(refusal)
    }

    private fun refused(why: LinkRefusal): WrenchUse? = why.key.takeIf(TrackItem::isSaid)?.let { WrenchUse.Refused(it) }

    private fun wayUse(network: TrackNetwork, level: Level, aim: Aim, reached: BlockReached?): WrenchUse? {
        val aimed = AimedSpans.aimed(aim, network, level, reached) ?: return null
        val link = aimed.link
        if (link.gauge.isGravity) return null
        val faced = OneWays.anchorFacedAlong(link, network, aimed.at, aim.look)
        val now = network.oneWayTowardOf(link)
        val next = when (now) {
            null -> faced
            faced -> link.endAcrossFrom(faced).anchor
            else -> null
        }
        return WrenchUse.SetWay(link, next, isFirstSet = now == null, at = aimed.at)
    }

    /**
     * The next look of the bogey at [at], where it is one off the track, on a car or not: the next gauge's bogey, wide's only where there is
     * room beside it across its wheels for its partner.
     */
    private fun bogeyLookUse(level: Level, at: BlockPos, network: TrackNetwork): WrenchUse? {
        val state = level.getBlockState(at)
        val bogey = state.block as? BogeyBlock ?: return null
        val isOnTrack = state.getValue(BogeyBlock.MOUNTED) && LineOfTheDock.isOnTrack(at, network)
        if (isOnTrack) return null
        val gauges = Gauge.CAR_GAUGES
        val later = (1..gauges.size).map { gauges[(gauges.indexOf(bogey.gauge) + it) % gauges.size] }
        val rail = state.getValue(BogeyBlock.RAIL)
        val along = state.getValue(BogeyBlock.ALONG)
        fun partnerFor(gauge: Gauge): Direction? = if (gauge != Gauge.WIDE) null else Direction.entries.firstOrNull { side ->
            val isAcrossTheWheels = side.axis != along && side.axis != rail.axis
            isAcrossTheWheels && level.getBlockState(at.relative(side)).canBeReplaced()
        }
        val to = later.first { it != Gauge.WIDE || partnerFor(it) != null }
        return WrenchUse.ChangeBogeyLook(at, to, partnerFor(to))
    }

    /** Whether [aim] runs level along one of north, south, east and west, or straight up or down. */
    fun isSquaredToTheWorld(aim: Vec3): Boolean {
        val isLevel = abs(aim.y) < SQUARE_WITHIN
        val isAlongTheGrid = max(abs(aim.x), abs(aim.z)) > 1 - SQUARE_WITHIN
        val isUpright = abs(aim.y) > 1 - SQUARE_WITHIN
        return isUpright || (isLevel && isAlongTheGrid)
    }

    /** Does [use], made with [stack] by [player]. */
    fun make(use: WrenchUse, stack: ItemStack, player: ServerPlayer, level: ServerLevel) {
        when (use) {
            is WrenchUse.StartTransfer -> {
                stack.set(LocomotionContent.TRANSFER_FROM, GlobalPos.of(level.dimension(), use.anchor))
                player.sendOverlayMessage(TrackItem.message("transfer_from"))
            }
            is WrenchUse.LayTransfer -> {
                val refusal = Tracks.of(level).transfer(use.from, use.to, level)
                if (refusal != null) return TrackItem.tellOf(player, refusal.key)
                stack.remove(LocomotionContent.TRANSFER_FROM)
            }
            is WrenchUse.CancelTransfer -> stack.remove(LocomotionContent.TRANSFER_FROM)
            is WrenchUse.SetWay -> {
                Tracks.of(level).setOneWay(use.link, use.toward)
                level.playSound(null, BlockPos.containing(use.at), SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.BLOCKS, 1.0f, 1.0f)
            }
            is WrenchUse.OpenSettings -> {
                val stop = (level.getBlockEntity(use.anchor) as? TrackAnchorBlockEntity)?.stop ?: StopSettings.PLAIN
                Services.NETWORK.sendToPlayer(player, OpenAnchorPayload(use.anchor, stop))
            }
            is WrenchUse.ChangeBogeyLook -> changeLook(use, level)
            is WrenchUse.Refused -> player.sendOverlayMessage(use.hint)
        }
    }

    /** The bogey made the one of [use]'s gauge, its wheels and way kept; a wide one's partner put beside it, a wide one's taken away with it. */
    private fun changeLook(use: WrenchUse.ChangeBogeyLook, level: ServerLevel) {
        val was = level.getBlockState(use.bogey)
        val bogey = LocomotionContent.bogeyFor(use.to) ?: return
        val made = listOf(BogeyBlock.RAIL, BogeyBlock.ALONG, BogeyBlock.MOUNTED).fold(bogey.defaultBlockState()) { made, property -> made.withValueOf(property, was) }
        val partner = use.partner
        if (partner == null) {
            level.setBlock(use.bogey, made, Block.UPDATE_ALL)
        } else {
            level.setBlock(use.bogey, made.setValue(WideBogeyBlock.PARTNER, partner), Block.UPDATE_ALL)
            level.setBlock(use.bogey.relative(partner), made.setValue(WideBogeyBlock.PARTNER, partner.opposite), Block.UPDATE_ALL)
        }
        level.playSound(null, use.bogey, SoundEvents.CHAIN_PLACE, SoundSource.BLOCKS, 1.0f, 1.0f)
    }

    private fun <T : Comparable<T>> BlockState.withValueOf(property: Property<T>, other: BlockState): BlockState = setValue(property, other.getValue(property))

    /** Why the anchor at [anchor] on [network] may not be made a dock: only one whose track runs square to the world may. */
    fun whyNoDock(anchor: BlockPos, network: TrackNetwork): Component? =
        if (isSquaredToTheWorld(network.aimOf(anchor))) null else TrackItem.message("dock_needs_square", Component.keybind(SQUARE_TO_THE_WORLD_KEY))

    /** Whether the anchor at [anchor] may be of any kind but plain: not on gravity track, which no car runs on. */
    fun mayHaveAKind(anchor: BlockPos, network: TrackNetwork): Boolean = network.linksAt(anchor).none { it.gauge.isGravity }

    /** Makes the anchor at [anchor] of [kind], its track kept; a dock's platform toward [player]. */
    fun setKind(anchor: BlockPos, kind: AnchorKind, player: ServerPlayer, level: ServerLevel) {
        val network = Tracks.of(level).network
        val isSettable = AnchorKind.of(level.getBlockState(anchor)) != null
        val mayBeOfThatKind = when (kind) {
            AnchorKind.PLAIN -> true
            AnchorKind.HOLDING_DOCK -> mayHaveAKind(anchor, network)
            AnchorKind.DOCK -> mayHaveAKind(anchor, network) && whyNoDock(anchor, network) == null
        }
        if (!isSettable || !mayBeOfThatKind) return
        val made = SettableAnchorBlock.stateOf(kind, player.direction.opposite)
        level.setBlock(anchor, made, Block.UPDATE_ALL)
        val sound = made.soundType
        level.playSound(null, anchor, sound.placeSound, SoundSource.BLOCKS, (sound.volume + 1) / 2, sound.pitch * REMADE_PITCH)
    }

    private const val REMADE_PITCH = 0.8f
}
