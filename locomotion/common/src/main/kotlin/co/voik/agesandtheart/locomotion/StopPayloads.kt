package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.CarsAsBlocks
import co.voik.agesandtheart.locomotion.body.GroundAtDocks
import co.voik.agesandtheart.locomotion.track.BuildingSide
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
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import java.util.BitSet
import java.util.Optional

/** Opens the screen of the anchor at [anchor], showing what it says of itself as a [stop], or would as a dock. */
data class OpenAnchorPayload(val anchor: BlockPos, val stop: StopSettings) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<OpenAnchorPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<OpenAnchorPayload> = CustomPacketPayload.Type(Locomotion.id("open_anchor"))
        val STREAM_CODEC: StreamCodec<ByteBuf, OpenAnchorPayload> = StreamCodec.composite(
            BlockPos.STREAM_CODEC, OpenAnchorPayload::anchor,
            ByteBufCodecs.fromCodec(StopSettings.CODEC), OpenAnchorPayload::stop,
            ::OpenAnchorPayload,
        )
    }
}

/** A player making the anchor at [anchor] of [kind], from its screen. */
data class SetAnchorKindPayload(val anchor: BlockPos, val kind: AnchorKind) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<SetAnchorKindPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<SetAnchorKindPayload> = CustomPacketPayload.Type(Locomotion.id("set_anchor_kind"))
        val STREAM_CODEC: StreamCodec<ByteBuf, SetAnchorKindPayload> = StreamCodec.composite(
            BlockPos.STREAM_CODEC, SetAnchorKindPayload::anchor,
            AnchorKind.STREAM_CODEC, SetAnchorKindPayload::kind,
            ::SetAnchorKindPayload,
        )

        fun handle(player: ServerPlayer, payload: SetAnchorKindPayload) {
            if (mayWorkTheAnchor(player, payload.anchor)) TrackWrench.setKind(payload.anchor, payload.kind, player, player.level())
        }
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

/** Whether [player] may work the anchor at [anchor] from its screen: within their reach and a little beyond, where they may work blocks. */
private fun mayWorkTheAnchor(player: ServerPlayer, anchor: BlockPos): Boolean =
    player.isWithinBlockInteractionRange(anchor, DOCK_REACH_TO_SPARE) && player.level().mayInteract(player, anchor)

private fun mayWorkTheDock(player: ServerPlayer, dock: BlockPos): Boolean =
    mayWorkTheAnchor(player, dock) && SettableAnchorBlock.isADock(player.level().getBlockState(dock))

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
            Services.NETWORK.sendToPlayer(player, SceneryPayload.of(payload.dock, player.level()))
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
            if (!mayWorkTheAnchor(player, payload.anchor)) return
            val block = level.getBlockState(payload.anchor).block
            val isAnAnchor = block is TrackAnchorBlock && block !is TurntableBlock
            if (isAnAnchor) Tracks.of(level).setOrientationBoundary(payload.anchor, payload.locksOn.orElse(null), level)
        }
    }
}

/** A player having the dock at [dock] take nothing for its scenery, from its screen. */
data class ClearSceneryPayload(val dock: BlockPos) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<ClearSceneryPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<ClearSceneryPayload> = CustomPacketPayload.Type(Locomotion.id("clear_scenery"))
        val STREAM_CODEC: StreamCodec<ByteBuf, ClearSceneryPayload> = BlockPos.STREAM_CODEC.map(::ClearSceneryPayload, ClearSceneryPayload::dock)

        fun handle(player: ServerPlayer, payload: ClearSceneryPayload) {
            if (!mayWorkTheDock(player, payload.dock)) return
            GroundAtDocks.of(player.level()).forget(payload.dock)
            player.sendOverlayMessage(CallButtonBlock.message("scenery_cleared"))
            Services.NETWORK.sendToPlayer(player, SceneryPayload.of(payload.dock, player.level()))
        }
    }
}

/** A client shown the scenery of the dock at [dock] asking what it is now. */
data class WantSceneryPayload(val dock: BlockPos) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<WantSceneryPayload> = TYPE

    companion object {
        /** How near a player must be to a dock to be told its scenery, in blocks. */
        const val TOLD_WITHIN = 64.0

        val TYPE: CustomPacketPayload.Type<WantSceneryPayload> = CustomPacketPayload.Type(Locomotion.id("want_scenery"))
        val STREAM_CODEC: StreamCodec<ByteBuf, WantSceneryPayload> = BlockPos.STREAM_CODEC.map(::WantSceneryPayload, WantSceneryPayload::dock)

        fun handle(player: ServerPlayer, payload: WantSceneryPayload) {
            val level = player.level()
            val isNear = payload.dock.closerToCenterThan(player.position(), TOLD_WITHIN) && level.isLoaded(payload.dock)
            if (!isNear || !SettableAnchorBlock.isADock(level.getBlockState(payload.dock))) return
            Services.NETWORK.sendToPlayer(player, SceneryPayload.of(payload.dock, level))
        }
    }
}

/** The blocks about the dock at [dock] that are its scenery now: a bit for each block of its reach, in [packed]. */
class SceneryPayload private constructor(val dock: BlockPos, private val packed: ByteArray) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<SceneryPayload> = TYPE

    val blocks: Set<BlockPos> get() {
        val reach = BuildingSide.reachAbout(dock)
        return BitSet.valueOf(packed).stream().mapToObj { index ->
            val alongZ = index / reach.xSpan
            BlockPos(reach.minX() + index % reach.xSpan, reach.minY() + alongZ / reach.zSpan, reach.minZ() + alongZ % reach.zSpan)
        }.toList().filterTo(HashSet(), reach::isInside)
    }

    companion object {
        /** More than a bit for each block of the reach takes. */
        private const val MOST_BYTES = 8192

        val TYPE: CustomPacketPayload.Type<SceneryPayload> = CustomPacketPayload.Type(Locomotion.id("scenery"))
        val STREAM_CODEC: StreamCodec<ByteBuf, SceneryPayload> = StreamCodec.composite(
            BlockPos.STREAM_CODEC, SceneryPayload::dock,
            ByteBufCodecs.byteArray(MOST_BYTES), SceneryPayload::packed,
            ::SceneryPayload,
        )

        fun of(dock: BlockPos, level: ServerLevel): SceneryPayload = of(dock, MakingACar.sceneryStandingAt(dock, level))

        fun of(dock: BlockPos, blocks: Collection<BlockPos>): SceneryPayload {
            val reach = BuildingSide.reachAbout(dock)
            val held = BitSet()
            for (block in blocks) {
                if (reach.isInside(block)) held.set(((block.y - reach.minY()) * reach.zSpan + (block.z - reach.minZ())) * reach.xSpan + (block.x - reach.minX()))
            }
            return SceneryPayload(dock, held.toByteArray())
        }
    }
}
