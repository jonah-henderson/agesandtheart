package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.track.BuildingSide
import io.kotest.core.spec.style.FunSpec
import io.netty.buffer.Unpooled
import net.minecraft.core.BlockPos

/** A dock's scenery reaches a client as the blocks it is. */
class SceneryPayloadCheck : FunSpec({
    test("every block of a dock's reach comes through where it is, and none beyond it") {
        val dock = BlockPos(-13, 70, 1005)
        val reach = BuildingSide.reachAbout(dock)
        val within = BlockPos.betweenClosed(reach.minX(), reach.minY(), reach.minZ(), reach.maxX(), reach.maxY(), reach.maxZ())
            .map(BlockPos::immutable).filter { (it.x * 7 + it.y * 3 + it.z) % 5 == 0 }.toSet()
        val sent = Unpooled.buffer()
        SceneryPayload.STREAM_CODEC.encode(sent, SceneryPayload.of(dock, within + BlockPos(reach.maxX() + 1, dock.y, dock.z)))
        val received = SceneryPayload.STREAM_CODEC.decode(sent)
        check(received.dock == dock && received.blocks == within) { "${received.blocks.size} blocks came through of ${within.size} sent" }
    }
})
