package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.CarsAsBlocks
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Side
import co.voik.agesandtheart.locomotion.track.StopSettings
import co.voik.agesandtheart.platform.Services
import io.netty.buffer.ByteBuf
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerPlayer
import java.util.Optional

/** Opens the screen of the dock at [dock], showing what it says of itself now. */
data class EditStopPayload(val dock: BlockPos, val stop: StopSettings) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<EditStopPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<EditStopPayload> = CustomPacketPayload.Type(Locomotion.id("edit_stop"))
        val STREAM_CODEC: StreamCodec<ByteBuf, EditStopPayload> = StreamCodec.composite(
            BlockPos.STREAM_CODEC, EditStopPayload::dock,
            ByteBufCodecs.fromCodec(StopSettings.CODEC), EditStopPayload::stop,
            ::EditStopPayload,
        )
    }
}

/** A player setting what the dock at [dock] says of itself, from its screen. */
data class SetStopPayload(val dock: BlockPos, val stop: StopSettings) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<SetStopPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<SetStopPayload> = CustomPacketPayload.Type(Locomotion.id("set_stop"))
        val STREAM_CODEC: StreamCodec<ByteBuf, SetStopPayload> = StreamCodec.composite(
            BlockPos.STREAM_CODEC, SetStopPayload::dock,
            ByteBufCodecs.fromCodec(StopSettings.CODEC), SetStopPayload::stop,
            ::SetStopPayload,
        )

        fun handle(player: ServerPlayer, payload: SetStopPayload) {
            if (mayWorkTheDock(player, payload.dock)) Docks.setStop(player.level(), payload.dock, payload.stop)
        }
    }
}

/**
 * Whether [player] may work the dock at [dock] from its screen: it is one, within their reach and a little beyond, where they
 * may work blocks.
 */
private fun mayWorkTheDock(player: ServerPlayer, dock: BlockPos): Boolean {
    val level = player.level()
    val isInReach = player.isWithinBlockInteractionRange(dock, DOCK_REACH_TO_SPARE) && level.mayInteract(player, dock)
    return isInReach && DockBlock.exitSideOf(level.getBlockState(dock)) != null
}

private const val DOCK_REACH_TO_SPARE = 2.0

/** A player asking what the car built at the dock at [dock] would be, from its screen. */
data class DetectCarPayload(val dock: BlockPos, val isFlipped: Boolean = false) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<DetectCarPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<DetectCarPayload> = CustomPacketPayload.Type(Locomotion.id("detect_car"))
        val STREAM_CODEC: StreamCodec<ByteBuf, DetectCarPayload> = StreamCodec.composite(
            BlockPos.STREAM_CODEC, DetectCarPayload::dock,
            ByteBufCodecs.BOOL, DetectCarPayload::isFlipped,
            ::DetectCarPayload,
        )

        fun handle(player: ServerPlayer, payload: DetectCarPayload) {
            if (!mayWorkTheDock(player, payload.dock)) return
            val detection = MakingACar.detect(payload.dock, player.level(), payload.isFlipped)
            DetectedCars.keep(player, payload.dock, detection.blocks)
            Services.NETWORK.sendToPlayer(player, CarDetectedPayload.of(payload.dock, detection, afterMaking = false, isFlipped = payload.isFlipped))
        }
    }
}

/** Something wrong with a car to be made: why, and where, if it is one block, or which gauge of track, if it wants a bogey for one. */
data class CarProblem(val reason: String, val at: Optional<BlockPos>, val gauge: Optional<Gauge>) {
    companion object {
        fun of(refused: CarsAsBlocks.Refused) = CarProblem(refused.reason, Optional.ofNullable(refused.at), Optional.ofNullable(refused.gauge))

        val STREAM_CODEC: StreamCodec<ByteBuf, CarProblem> = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, CarProblem::reason,
            ByteBufCodecs.optional(BlockPos.STREAM_CODEC), CarProblem::at,
            ByteBufCodecs.optional(ByteBufCodecs.fromCodec(Gauge.CODEC)), CarProblem::gauge,
            ::CarProblem,
        )
    }
}

/**
 * What the car built at the dock at [dock] would be: its [blocks] in the world, what is wrong with it, the way it would face,
 * whether that was [isFlipped] from the way it would have, and the [stamp] making it must name. [afterMaking] where it
 * answers making, which found it changed or wrong.
 */
data class CarDetectedPayload(
    val dock: BlockPos,
    val blocks: List<BlockPos>,
    val problems: List<CarProblem>,
    val stamp: Int,
    val afterMaking: Boolean,
    val facing: Optional<Direction> = Optional.empty(),
    val isFlipped: Boolean = false,
) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<CarDetectedPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<CarDetectedPayload> = CustomPacketPayload.Type(Locomotion.id("car_detected"))
        val STREAM_CODEC: StreamCodec<ByteBuf, CarDetectedPayload> = StreamCodec.composite(
            BlockPos.STREAM_CODEC, CarDetectedPayload::dock,
            BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list()), CarDetectedPayload::blocks,
            CarProblem.STREAM_CODEC.apply(ByteBufCodecs.list()), CarDetectedPayload::problems,
            ByteBufCodecs.INT, CarDetectedPayload::stamp,
            ByteBufCodecs.BOOL, CarDetectedPayload::afterMaking,
            ByteBufCodecs.optional(Direction.STREAM_CODEC), CarDetectedPayload::facing,
            ByteBufCodecs.BOOL, CarDetectedPayload::isFlipped,
            ::CarDetectedPayload,
        )

        fun of(dock: BlockPos, detection: MakingACar.Detection, afterMaking: Boolean, isFlipped: Boolean) = CarDetectedPayload(
            dock, detection.blocks.toList(), detection.problems.map(CarProblem::of), detection.stamp, afterMaking,
            Optional.ofNullable(detection.facing), isFlipped,
        )
    }
}

/** A player making the car built at the dock at [dock] a car, from its screen, as it was detected with [stamp]. */
data class MakeCarPayload(val dock: BlockPos, val stamp: Int, val isFlipped: Boolean = false) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<MakeCarPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<MakeCarPayload> = CustomPacketPayload.Type(Locomotion.id("make_car"))
        val STREAM_CODEC: StreamCodec<ByteBuf, MakeCarPayload> = StreamCodec.composite(
            BlockPos.STREAM_CODEC, MakeCarPayload::dock,
            ByteBufCodecs.INT, MakeCarPayload::stamp,
            ByteBufCodecs.BOOL, MakeCarPayload::isFlipped,
            ::MakeCarPayload,
        )

        /** Told it was made; or, where the car changed since it was detected or something is wrong, shown it again. */
        fun handle(player: ServerPlayer, payload: MakeCarPayload) {
            if (!mayWorkTheDock(player, payload.dock)) return
            val detection = MakingACar.make(payload.dock, payload.stamp, player.level(), payload.isFlipped)
            DetectedCars.keep(player, payload.dock, detection?.blocks.orEmpty())
            if (detection == null) {
                player.sendOverlayMessage(CallButtonBlock.message("car_made"))
                Services.NETWORK.sendToPlayer(player, CarDetectedPayload(payload.dock, emptyList(), emptyList(), 0, afterMaking = true))
                return
            }
            Services.NETWORK.sendToPlayer(player, CarDetectedPayload.of(payload.dock, detection, afterMaking = true, isFlipped = payload.isFlipped))
        }
    }
}

/** A player taking everything about the dock at [dock] as it stands now for its scenery, from its screen. */
data class MarkSceneryPayload(val dock: BlockPos) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<MarkSceneryPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<MarkSceneryPayload> = CustomPacketPayload.Type(Locomotion.id("mark_scenery"))
        val STREAM_CODEC: StreamCodec<ByteBuf, MarkSceneryPayload> = BlockPos.STREAM_CODEC.map(::MarkSceneryPayload, MarkSceneryPayload::dock)

        fun handle(player: ServerPlayer, payload: MarkSceneryPayload) {
            if (!mayWorkTheDock(player, payload.dock)) return
            val refusal = MakingACar.markScenery(payload.dock, player.level())
            val message = refusal?.let { CallButtonBlock.message("cannot_mark_scenery.${it.reason}", *it.about) } ?: CallButtonBlock.message("scenery_marked")
            player.sendOverlayMessage(message)
        }
    }
}

/**
 * A player setting, from its screen, the side of the anchor at [anchor] on which cars lock their orientation, unlocking it
 * on the other; or neither where [locksOn] is empty.
 */
data class SetOrientationBoundaryPayload(val anchor: BlockPos, val locksOn: Optional<Side>) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<SetOrientationBoundaryPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<SetOrientationBoundaryPayload> = CustomPacketPayload.Type(Locomotion.id("set_orientation_boundary"))
        val STREAM_CODEC: StreamCodec<ByteBuf, SetOrientationBoundaryPayload> = StreamCodec.composite(
            BlockPos.STREAM_CODEC, SetOrientationBoundaryPayload::anchor,
            ByteBufCodecs.optional(ByteBufCodecs.fromCodec(Side.CODEC)), SetOrientationBoundaryPayload::locksOn,
            ::SetOrientationBoundaryPayload,
        )

        fun handle(player: ServerPlayer, payload: SetOrientationBoundaryPayload) {
            val level = player.level()
            val mayWorkIt = player.isWithinBlockInteractionRange(payload.anchor, DOCK_REACH_TO_SPARE) && level.mayInteract(player, payload.anchor)
            if (!mayWorkIt) return
            val block = level.getBlockState(payload.anchor).block
            val isAnAnchor = block is TrackAnchorBlock && block !is TurntableBlock
            if (isAnAnchor) Tracks.of(level).setOrientationBoundary(payload.anchor, payload.locksOn.orElse(null), level)
        }
    }
}

/** Opens the screen of the anchor at [anchor], which shows a car on a line through it standing there. */
data class ShowCarPayload(val anchor: BlockPos) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<ShowCarPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<ShowCarPayload> = CustomPacketPayload.Type(Locomotion.id("show_car"))
        val STREAM_CODEC: StreamCodec<ByteBuf, ShowCarPayload> = BlockPos.STREAM_CODEC.map(::ShowCarPayload, ShowCarPayload::anchor)
    }
}
