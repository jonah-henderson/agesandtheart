package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.ride.BesideACar
import co.voik.agesandtheart.locomotion.ride.CarFrame
import co.voik.agesandtheart.locomotion.ride.CarPose
import io.kotest.core.spec.style.FunSpec
import net.minecraft.SharedConstants
import net.minecraft.core.BlockPos
import net.minecraft.server.Bootstrap
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import org.joml.Quaterniond
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** What keeps whoever is outside a car out of it, at whatever angle it stands. */
class BesideACarCheck : FunSpec({
    SharedConstants.tryDetectVersion()
    Bootstrap.bootStrap()

    /** A room five blocks square, walled all round but for a way in at the middle of its right side, its floor a block thick. */
    val room = run {
        val stone = Blocks.STONE.defaultBlockState()
        val floor = (0..4).flatMap { x -> (0..4).map { z -> BlockPos(x, 0, z) } }
        val walls = floor.filter { it.x in listOf(0, 4) || it.z in listOf(0, 4) }.filterNot { it.x == 4 && it.z == 2 }
        CarBody((floor + walls.flatMap { listOf(it.above(), it.above(2)) }).associateWith { stone })
    }

    fun standing(turned: Double, leaning: Double) =
        CarPose.turnedAs(CarPose(Vec3(100.0, 64.0, 100.0), Vec3(0.0, 0.0, -1.0), Quaterniond(), Vec3.ZERO), Quaterniond().rotateY(turned).rotateZ(leaning))

    /** Everywhere in the car's space one is who sets off from [from], in the world, and walks [way] for five seconds. */
    fun walked(pose: CarPose, from: Vec3, way: Vec3): List<Vec3> = generateSequence(from) { feet ->
        val beside = BesideACar(pose, room, feet, WIDE, TALL, reach = 1.0)
        feet.add(beside.allowed(way.scale(WALKS), stepUp = 0.6, isOnGround = true))
    }.take(100).map(pose::fromFloorOf).toList()

    test("nobody walks through the side of a car turned or leaning any way") {
        for (turned in listOf(0.2, PI / 4, 2.0)) for (leaning in listOf(0.0, 0.2, -0.2)) {
            val pose = standing(turned, leaning)
            for (around in 0..<24) for (askew in listOf(-0.6, 0.0, 0.6)) {
                val angle = around * PI / 12
                val out = Vec3(cos(angle), 0.0, sin(angle))
                val way = Vec3(-cos(angle + askew), 0.0, -sin(angle + askew))
                val cameIn = walked(pose, pose.placeFromFloor(Vec3(0.0, room.bounds.minY + 1.5, 0.0)).add(out.scale(6.0)), way).firstOrNull(room.bounds::contains)
                val isAtTheDoor = cameIn == null || (cameIn.x > 2 && cameIn.z in -0.5..0.5)
                check(isAtTheDoor) { "turned $turned and leaning $leaning, one walking in from $angle, $askew askew, came in at $cameIn" }
            }
        }
    }

    test("one who walks into an empty corner of a car's box is not over its floor, and one inside is") {
        val stone = Blocks.STONE.defaultBlockState()
        val nose = BlockPos(1, 1, -1)
        val nosed = CarBody((0..2).flatMap { x -> (0..2).flatMap { z -> (0..2).map { y -> BlockPos(x, y, z) } } }.plus(nose).associateWith { stone })
        val pose = standing(PI / 4, leaning = 0.0)
        val ground = nosed.bounds.minY + 0.5
        val corner = generateSequence(pose.placeFromFloor(Vec3(nosed.bounds.minX + 0.5, ground, nosed.bounds.minZ - 2))) { feet ->
            feet.add(BesideACar(pose, nosed, feet, WIDE, TALL, reach = 1.0).allowed(pose.turned(Vec3(0.0, 0.0, WALKS)), stepUp = 0.0, isOnGround = true))
        }.take(40).map(pose::fromFloorOf).last()
        check(corner in nosed.bounds) { "walked only to $corner" }
        check(CarFrame.dropToTheFloor(nosed, corner) == null) { "the car's floor is under $corner" }
        val inside = Vec3(0.0, room.bounds.minY + 1.5, 0.0)
        check(CarFrame.dropToTheFloor(room, inside) == 0.5) { "it is not half a block down to the floor from $inside" }
    }

    test("a way in at an angle is walked in at, and a floor within a step is stepped up onto") {
        val pose = standing(PI / 5, leaning = 0.05)
        val doorstep = pose.placeFromFloor(Vec3(4.0, room.bounds.minY + 0.7, 0.0))
        val feet = walked(pose, doorstep, pose.turned(Vec3(-1.0, 0.0, 0.0)).multiply(1.0, 0.0, 1.0).normalize()).last()
        check(feet.x < 1.2 && feet.y >= room.bounds.minY + 0.99) { "got to $feet" }
    }

    test("one falling beside a leaning car falls as fast, and one landing on it stops") {
        val pose = standing(PI / 5, leaning = 0.2)
        fun fell(from: Vec3): Vec3 = BesideACar(pose, room, pose.placeFromFloor(from), WIDE, TALL, reach = 1.0).allowed(Vec3(0.0, -0.5, 0.0), stepUp = 0.6, isOnGround = false)
        val beside = fell(Vec3(room.bounds.maxX + WIDE / 2 + 0.01, room.bounds.minY + 1.0, -1.5))
        check(beside.y == -0.5 && beside.horizontalDistance() > 0) { "fell $beside beside it" }
        val above = fell(Vec3(-2.0, room.bounds.maxY + 0.1, 0.0))
        check(above.y in -0.15..-0.05) { "fell $above onto it" }
    }
})

private const val WIDE = 0.6
private const val TALL = 1.8
private const val WALKS = 0.2
