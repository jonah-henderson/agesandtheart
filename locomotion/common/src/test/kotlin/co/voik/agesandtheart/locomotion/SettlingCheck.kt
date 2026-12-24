package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.PoseByTick
import co.voik.agesandtheart.locomotion.ride.RideClock
import co.voik.agesandtheart.locomotion.ride.Settling
import io.kotest.core.spec.style.FunSpec
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import org.joml.Quaterniond

/** What keeps a rider on a car's floor as it sets off: got clear of what they are sunk into, and carried from where the car was. */
class SettlingCheck : FunSpec({
    val floor = AABB(0.0, 0.0, 0.0, 3.0, 1.0, 3.0)
    val wall = AABB(2.0, 1.0, 0.0, 3.0, 3.0, 3.0)
    val slab = AABB(0.0, 1.0, 0.0, 1.0, 1.5, 3.0)

    fun rider(x: Double, y: Double) = AABB(x - 0.3, y, 1.2, x + 0.3, y + 1.8, 1.8)

    fun isClear(box: AABB, out: Vec3) = listOf(floor, wall, slab).none { it.deflate(1.0e-9).intersects(box.move(out)) }

    test("sunk into the floor and touching a wall, a rider is lifted onto the floor and off the wall") {
        val sunk = rider(x = 1.7 + 1.0e-6, y = 0.9)
        val out = Settling.outOf(listOf(wall, floor), sunk)
        check(isClear(sunk, out) && out.y < 0.11 && out.x < 0) { "moved by $out" }
    }

    test("a rider touching a slab beside them is not lifted onto it") {
        val out = Settling.outOf(listOf(slab, floor), rider(x = 1.3 - 1.0e-6, y = 1.0))
        check(out.y == 0.0 && out.x > 0) { "moved by $out" }
    }

    test("a line that changes between two ticks leaves where the car was as it was") {
        val clock = RideClock()
        val poses = PoseByTick()
        fun standingAt(height: Double) = CarPose(Vec3(0.0, height, 0.0), facing = Vec3(0.0, 0.0, -1.0), Quaterniond(), floor = Vec3.ZERO)
        clock.tick(100)
        poses.bringTo(clock) { standingAt(0.0) }
        // The line that arrives set off before this client's clock says it has.
        fun climbing(time: Double) = standingAt((time - 90) * 0.1)
        poses.bringTo(clock, ::climbing)
        clock.tick(101)
        poses.bringTo(clock, ::climbing)
        check(poses.before == standingAt(0.0)) { "a tick ago it was ${poses.before}" }
        check(poses.now == climbing(clock.time)) { "now it is ${poses.now}" }
    }
})
