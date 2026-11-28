package co.voik.agesandtheart.client.mirror

import io.kotest.core.spec.style.FunSpec
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3

/** That the plane of mirrors shown is the one looked at as much as the nearest, and is held while it stays about level. */
class MirrorChoiceCheck : FunSpec({
    val eye = Vec3.ZERO
    val lookingNorth = Vec3(0.0, 0.0, -1.0)
    fun ahead(blocks: Double) = MirrorPlane(Direction.SOUTH, Vec3(0.0, 0.0, -blocks))
    val onTheWallToTheRight = MirrorPlane(Direction.WEST, Vec3(3.0, 0.0, -1.7))

    fun chosenOf(choice: MirrorChoice, vararg seen: MirrorPlane): MirrorPlane? {
        seen.forEach { choice.offer(it, MirrorChoice.scoreOf(eye, lookingNorth, it)) }
        return choice.choose()
    }

    test("a mirror looked at beats a nearer one at the edge of sight") {
        val chosen = chosenOf(MirrorChoice(), onTheWallToTheRight, ahead(5.0))
        check(chosen?.key == ahead(5.0).key) { "chose $chosen" }
    }

    test("of two mirrors straight ahead, the nearer is shown") {
        val chosen = chosenOf(MirrorChoice(), ahead(8.0), ahead(2.0))
        check(chosen?.key == ahead(2.0).key) { "chose $chosen" }
    }

    test("the plane shown is held against one only a little better, and gives way to one clearly better") {
        val choice = MirrorChoice()
        val shown = ahead(4.0)
        val other = MirrorPlane(Direction.EAST, Vec3(-1.0, 0.0, 0.0))
        choice.offer(shown, 4.0)
        choice.choose()

        choice.offer(shown, 4.0)
        choice.offer(other, 4.0 * 0.9)
        check(choice.choose()?.key == shown.key) { "gave way to a plane only a tenth better" }

        choice.offer(shown, 4.0)
        choice.offer(other, 4.0 * 0.6)
        check(choice.choose()?.key == other.key) { "held against a plane much better" }
    }

    test("a plane no longer seen gives way, and nothing seen shows nothing") {
        val choice = MirrorChoice()
        chosenOf(choice, ahead(2.0))
        check(chosenOf(choice, ahead(9.0))?.key == ahead(9.0).key) { "held a plane no longer seen" }
        check(chosenOf(choice) == null) { "showed a plane with no mirror seen" }
    }

    test("distance is to the nearest of the glass, so a mirror beside the eye counts as near") {
        val besideTheEye = MirrorPlane(Direction.SOUTH, Vec3(0.4, 0.0, -0.5))
        val nearest = MirrorChoice.scoreOf(eye, lookingNorth, besideTheEye)
        check(nearest < 1.0) { "scored $nearest for glass half a block ahead" }
    }
})
