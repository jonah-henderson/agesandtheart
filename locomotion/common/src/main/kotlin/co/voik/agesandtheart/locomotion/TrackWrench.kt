package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.Aim
import co.voik.agesandtheart.locomotion.body.BogeyBlock
import co.voik.agesandtheart.locomotion.body.CarriedBlocks
import co.voik.agesandtheart.locomotion.body.WideBogeyBlock
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import co.voik.agesandtheart.platform.Services
import io.netty.buffer.ByteBuf
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.GlobalPos
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.util.StringRepresentable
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
import com.mojang.serialization.Codec
import kotlin.math.abs
import kotlin.math.max
import java.util.function.Consumer

/** What the track wrench does, cycled with the key that turns an anchor's next axis. */
enum class WrenchMode(private val key: String) : StringRepresentable {
    TRACK("track"),
    DOCKS("docks"),
    SETTINGS("settings"),
    ;

    override fun getSerializedName(): String = key

    val next: WrenchMode get() = entries[(ordinal + 1) % entries.size]

    companion object {
        val CODEC: Codec<WrenchMode> = StringRepresentable.fromEnum { entries.toTypedArray() }
        val STREAM_CODEC: StreamCodec<ByteBuf, WrenchMode> = ByteBufCodecs.idMapper({ entries[it] }, WrenchMode::ordinal)
    }
}

/** The kind of anchor the docks mode makes of one, in its turn: a plain anchor a dock, a dock a holding dock, and that plain again. */
enum class AnchorKind { PLAIN, DOCK, HOLDING_DOCK }

/**
 * What one use of the track wrench would do, worked out the same on the client, for its hint, and on the server, which does
 * it; or why it would do nothing.
 */
sealed interface WrenchUse {
    data class StartTransfer(val anchor: BlockPos) : WrenchUse
    data class LayTransfer(val from: BlockPos, val to: BlockPos) : WrenchUse
    data class SetWay(val link: Link, val toward: BlockPos?, val isFirstSet: Boolean, val at: Vec3) : WrenchUse
    data class MakeAnchor(val anchor: BlockPos, val kind: AnchorKind) : WrenchUse
    data class OpenSettings(val anchor: BlockPos, val isADock: Boolean) : WrenchUse
    data class ChangeBogeyLook(val bogey: BlockPos, val to: Gauge, val partner: Direction?) : WrenchUse
    data class Refused(val key: String, val about: List<Any> = emptyList()) : WrenchUse

    /** What its hint says. */
    val hint: MutableComponent get() = when (this) {
        is StartTransfer -> TrackWrench.message("hint.start_transfer")
        is LayTransfer -> TrackWrench.message("hint.lay_transfer")
        is SetWay -> TrackWrench.message(
            when {
                toward == null -> "hint.both_ways"
                isFirstSet -> "hint.one_way"
                else -> "hint.turn_way"
            },
        )
        is MakeAnchor -> TrackWrench.message(
            when (kind) {
                AnchorKind.DOCK -> "hint.make_dock"
                AnchorKind.HOLDING_DOCK -> "hint.make_holding_dock"
                AnchorKind.PLAIN -> "hint.make_plain"
            },
        )
        is OpenSettings -> TrackWrench.message(if (isADock) "hint.open_dock" else "hint.open_anchor")
        is ChangeBogeyLook -> TrackWrench.message("hint.bogey_look")
        is Refused -> TrackItem.message(key, *about.toTypedArray())
    }

    val isRefused: Boolean get() = this is Refused

    /** What its hint goes on to explain, where what it makes needs it: what a holding point is for. */
    val explanation: MutableComponent? get() =
        if (this is MakeAnchor && kind == AnchorKind.HOLDING_DOCK) TrackWrench.message("hint.holding_dock_explained") else null
}

/**
 * The tool for what is set on track and never used up. In its track mode it lays a transfer, used on one anchor then
 * another, and sets a span's way; in its docks mode it makes a squared anchor a dock, a dock a holding dock and a holding dock
 * a plain anchor again; in its settings mode it opens an anchor's screen or a dock's. In any mode it changes the look of a bogey
 * put off the track to the next gauge's. Sneaking in the air, it lets go of a transfer begun.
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
        lines.accept(TrackWrench.message("tooltip", Component.keybind(TrackWrench.NEXT_MODE_KEY)).withStyle(ChatFormatting.GRAY))
    }

    override fun useOn(context: UseOnContext): InteractionResult {
        val player = context.player ?: return InteractionResult.PASS
        return usedBy(player, context.level, context.itemInHand, BlockReached(context.clickedPos, context.clickLocation.distanceTo(player.eyePosition)))
    }

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResult {
        val stack = player.getItemInHand(hand)
        if (player.isSecondaryUseActive && stack.has(LocomotionContent.TRANSFER_FROM)) {
            stack.remove(LocomotionContent.TRANSFER_FROM)
            return InteractionResult.SUCCESS
        }
        return usedBy(player, level, stack, reached = null)
    }

    private fun usedBy(player: Player, level: Level, stack: ItemStack, reached: BlockReached?): InteractionResult {
        val network = if (level is ServerLevel) Tracks.of(level).network else LinesSeen.networkIn(level)
        val use = TrackWrench.useOf(stack, level, network, Aim.of(player), reached) ?: return InteractionResult.PASS
        if (level is ServerLevel && player is ServerPlayer) TrackWrench.make(use, stack, player, level)
        return InteractionResult.SUCCESS
    }
}

object TrackWrench {
    fun message(what: String, vararg about: Any): MutableComponent = Component.translatable("wrench.${Locomotion.MOD_ID}.$what", *about)

    /** The name of the key that cycles the wrench's mode, as `TrackKeys` maps it. */
    const val NEXT_MODE_KEY = "key.${Locomotion.MOD_ID}.next_axis"

    /** The name of the key that squares the ends of laid track to the world, as `TrackKeys` maps it. */
    private const val SQUARE_TO_THE_WORLD_KEY = "key.${Locomotion.MOD_ID}.square_to_the_world"

    /** How near level and along the grid, or upright, an anchor's aim must be for it to count as squared to the world. */
    private const val SQUARE_WITHIN = 1.0e-3

    fun modeOf(stack: ItemStack): WrenchMode = stack.get(LocomotionContent.WRENCH_MODE) ?: WrenchMode.TRACK

    /** The wrench [player] holds, in either hand, if any. */
    fun heldBy(player: Player): ItemStack? = InteractionHand.entries.map(player::getItemInHand).firstOrNull { it.item is TrackWrenchItem }

    /**
     * What using [stack] would do, as [aim] meets the track in [level] on [network]: on the anchor [reached] where that is
     * one, and otherwise on the span aimed at nearer than the block reached; null where it would do nothing.
     */
    fun useOf(stack: ItemStack, level: Level, network: TrackNetwork, aim: Aim, reached: BlockReached?): WrenchUse? {
        val clicked = reached?.cell
        if (clicked != null) bogeyLookUse(level, clicked, network)?.let { return it }
        val anchor = clicked?.takeIf { TrackItem.isAnAnchor(level, it) }
        return when (modeOf(stack)) {
            WrenchMode.TRACK -> if (anchor != null) transferUse(stack, level, network, anchor) else wayUse(network, level, aim, reached)
            WrenchMode.DOCKS -> anchor?.let { dockUse(level.getBlockState(it), network, it) }
            WrenchMode.SETTINGS -> anchor?.let { WrenchUse.OpenSettings(it, level.getBlockState(it).block is DockBlock) }
        }
    }

    private fun transferUse(stack: ItemStack, level: Level, network: TrackNetwork, anchor: BlockPos): WrenchUse? {
        if (network.linksAt(anchor).any { it.gauge.isGravity }) return null
        val from = stack.get(LocomotionContent.TRANSFER_FROM)?.takeIf { it.dimension() == level.dimension() }?.pos()
        if (from == null || from == anchor) return WrenchUse.StartTransfer(anchor)
        return when (val laid = network.transferred(from, anchor)) {
            is TrackNetwork.Result.Done -> WrenchUse.LayTransfer(from, anchor)
            is TrackNetwork.Result.Refused -> laid.why.key.takeIf(TrackItem::isSaid)?.let { WrenchUse.Refused(it) }
        }
    }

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

    private fun dockUse(state: BlockState, network: TrackNetwork, anchor: BlockPos): WrenchUse? = when {
        state.block === LocomotionContent.TRACK_ANCHOR_BLOCK ->
            if (isSquaredToTheWorld(network.aimOf(anchor))) WrenchUse.MakeAnchor(anchor, AnchorKind.DOCK)
            else WrenchUse.Refused("dock_needs_square", listOf(Component.keybind(SQUARE_TO_THE_WORLD_KEY)))
        state.block is DockBlock -> WrenchUse.MakeAnchor(anchor, AnchorKind.HOLDING_DOCK)
        state.block is HoldingDockBlock -> WrenchUse.MakeAnchor(anchor, AnchorKind.PLAIN)
        else -> null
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
            is WrenchUse.SetWay -> {
                Tracks.of(level).setOneWay(use.link, use.toward)
                level.playSound(null, BlockPos.containing(use.at), SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.BLOCKS, 1.0f, 1.0f)
            }
            is WrenchUse.MakeAnchor -> remake(use, player, level)
            is WrenchUse.OpenSettings -> {
                val shown = if (use.isADock) EditStopPayload(use.anchor, Tracks.of(level).network.stopAt(use.anchor)) else ShowCarPayload(use.anchor)
                Services.NETWORK.sendToPlayer(player, shown)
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

    /** The anchor made the kind [use] says, its track and the car's block it carries kept; a dock's platform toward [player]. */
    private fun remake(use: WrenchUse.MakeAnchor, player: ServerPlayer, level: ServerLevel) {
        val made = when (use.kind) {
            AnchorKind.DOCK -> LocomotionContent.DOCK_BLOCK.defaultBlockState().setValue(DockBlock.FACING, player.direction.opposite)
            AnchorKind.HOLDING_DOCK -> LocomotionContent.HOLDING_DOCK_BLOCK.defaultBlockState()
            AnchorKind.PLAIN -> LocomotionContent.TRACK_ANCHOR_BLOCK.defaultBlockState()
        }
        val carried = CarriedBlocks.letGo(level, use.anchor)
        // A wide bogey's other half looks for the carried one as shapes are updated, so that waits until it is carried again.
        level.setBlock(use.anchor, made, Block.UPDATE_ALL or Block.UPDATE_KNOWN_SHAPE)
        carried?.let { (state, data) -> CarriedBlocks.carry(level, use.anchor, state, data) }
        made.updateNeighbourShapes(level, use.anchor, Block.UPDATE_ALL)
        made.block.setPlacedBy(level, use.anchor, made, player, ItemStack.EMPTY)
        val sound = made.soundType
        level.playSound(null, use.anchor, sound.placeSound, SoundSource.BLOCKS, (sound.volume + 1) / 2, sound.pitch * REMADE_PITCH)
    }

    private const val REMADE_PITCH = 0.8f
}

/** A player turning the track wrench they hold to its next mode. */
data object NextWrenchModePayload : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<NextWrenchModePayload> = TYPE

    val TYPE: CustomPacketPayload.Type<NextWrenchModePayload> = CustomPacketPayload.Type(Locomotion.id("next_wrench_mode"))
    val STREAM_CODEC: StreamCodec<ByteBuf, NextWrenchModePayload> = StreamCodec.unit(NextWrenchModePayload)

    fun handle(player: ServerPlayer, payload: NextWrenchModePayload) {
        val wrench = TrackWrench.heldBy(player) ?: return
        val mode = TrackWrench.modeOf(wrench).next
        wrench.set(LocomotionContent.WRENCH_MODE, mode)
        wrench.remove(LocomotionContent.TRANSFER_FROM)
    }
}
