package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import com.google.gson.JsonElement
import com.google.gson.JsonParser
import com.mojang.serialization.Codec
import com.mojang.serialization.JsonOps
import io.kotest.core.spec.style.FunSpec
import net.minecraft.SharedConstants
import net.minecraft.core.BlockPos
import net.minecraft.server.Bootstrap
import net.minecraft.world.level.block.Blocks

/** What Locomotion saved still reads where a block it names is no longer in the game. */
class SavedBlocksCheck : FunSpec({
    SharedConstants.tryDetectVersion()
    Bootstrap.bootStrap()

    val gone = "agesandtheart_locomotion:no_longer_a_block"

    fun <T> savedWithoutEmerald(codec: Codec<T>, value: T): JsonElement {
        val saved = codec.encodeStart(JsonOps.INSTANCE, value).getOrThrow().toString()
        return JsonParser.parseString(saved.replace("minecraft:emerald_block", gone))
    }

    test("a track network keeps its spans where a span's look is a block no longer in the game") {
        val start = BlockPos(0, 80, 0)
        val end = BlockPos(0, 80, 8)
        val laid = TrackNetwork(setOf(start, end), emptyList()).withLink(start, end, Gauge.STANDARD, holdsLaidTrack = false).first
        val looked = laid.withSpanLook(laid.links.single(), Blocks.EMERALD_BLOCK)
        val read = TrackNetwork.CODEC.parse(JsonOps.INSTANCE, savedWithoutEmerald(TrackNetwork.CODEC, looked)).result().orElse(null)
        check(read != null) { "the network failed to read" }
        check(read.links.size == 1) { "the span was kept" }
        check(read.spanLooks.isEmpty()) { "the look of a block no longer in the game was let go" }
    }

    test("a car's body keeps its other blocks where one is no longer in the game") {
        val body = CarBody(mapOf(BlockPos(0, 0, 0) to Blocks.EMERALD_BLOCK.defaultBlockState(), BlockPos(1, 0, 0) to Blocks.STONE.defaultBlockState()))
        val read = CarBody.CODEC.parse(JsonOps.INSTANCE, savedWithoutEmerald(CarBody.CODEC, body)).result().orElse(null)
        check(read != null) { "the body failed to read" }
        check(read.blocks == mapOf(BlockPos(1, 0, 0) to Blocks.STONE.defaultBlockState()))
    }
})
