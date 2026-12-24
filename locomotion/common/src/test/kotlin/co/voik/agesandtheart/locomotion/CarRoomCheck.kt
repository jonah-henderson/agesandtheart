package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.Holding
import co.voik.agesandtheart.locomotion.ride.CarOnTrack
import co.voik.agesandtheart.locomotion.ride.CarRoom
import co.voik.agesandtheart.locomotion.track.Mounting
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import io.kotest.core.spec.style.FunSpec
import net.minecraft.SharedConstants
import net.minecraft.core.BlockPos
import net.minecraft.server.Bootstrap
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.material.FluidState
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.Vec3

/** A car keeps inside the world, where its blocks can stand: one set down past the top of it would lose them. */
class CarRoomCheck : FunSpec({
    SharedConstants.tryDetectVersion()
    Bootstrap.bootStrap()

    val open = object : BlockGetter {
        override fun getBlockEntity(position: BlockPos): BlockEntity? = null
        override fun getBlockState(position: BlockPos): BlockState = Blocks.AIR.defaultBlockState()
        override fun getFluidState(position: BlockPos): FluidState = Fluids.EMPTY.defaultFluidState()
        override fun getHeight(): Int = 384
        override fun getMinY(): Int = -64
    }

    val mounting: Mounting = Course.entries.first().mounting
    val from = BlockPos(0, 306, 0)
    val to = BlockPos(0, 326, 40)
    val network = TrackNetwork(setOf(from, to), emptyList()).withLink(from, to, mounting.gauge, holdsLaidTrack = false).first
    val track = network.trackOf(checkNotNull(network.chainThrough(from)))
    val car = CarOnTrack(CarBody(mapOf(BlockPos.ZERO to Blocks.STONE.defaultBlockState()), emptyList()), Holding(mounting, Vec3.ZERO, 1.0))
    val startsAtTheBottom = track.pointAt(0.0).y < track.pointAt(track.length).y
    val bottom = if (startsAtTheBottom) 0.0 else track.length
    val top = track.length - bottom

    test("a car climbing past the top of the world is stopped under it") {
        val blocked = checkNotNull(CarRoom.firstBlocked(track, car, open, bottom, top)) { "nothing stopped it" }
        val lastClear = checkNotNull(blocked.lastClear) { "it could not set off at all" }
        check(track.pointAt(lastClear).y in 312.0..321.0) { "it stopped at y=${track.pointAt(lastClear).y}" }
    }

    test("a car past the top of the world already may come back down") {
        check(CarRoom.firstBlocked(track, car, open, top, bottom) == null) { "it was held up there" }
    }
})
