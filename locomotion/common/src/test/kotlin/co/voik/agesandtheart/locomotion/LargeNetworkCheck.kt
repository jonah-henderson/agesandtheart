package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.track.End
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.Side
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import io.kotest.core.spec.style.FunSpec
import io.netty.buffer.Unpooled
import net.minecraft.SharedConstants
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.server.Bootstrap

/** A large world's track still reaches its players, whose client would otherwise be disconnected by it. */
class LargeNetworkCheck : FunSpec({
    SharedConstants.tryDetectVersion()
    Bootstrap.bootStrap()

    test("a network of thousands of spans is read as it was sent") {
        val anchors = (0..SPANS).map { BlockPos(it * 12, 80, it % 7) }
        val links = anchors.zipWithNext { from, to -> Link(End(from, Side.entries.first()), End(to, Side.entries.last()), Gauge.STANDARD) }
        val overworld = ResourceKey.create(Registries.DIMENSION, Identifier.withDefaultNamespace("overworld"))
        val buffer = Unpooled.buffer()
        LinesHerePayload.STREAM_CODEC.encode(buffer, LinesHerePayload(overworld, TrackNetwork(anchors.toSet(), links), emptyList()))
        val read = LinesHerePayload.STREAM_CODEC.decode(buffer)
        check(read.network.links == links)
    }
}) {
    private companion object {
        const val SPANS = 5_000
    }
}
