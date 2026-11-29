package co.voik.agesandtheart.optics

import co.voik.agesandtheart.content.RimeColour
import io.kotest.core.spec.style.FunSpec
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction

/**
 * Light remembering the emitters that focused it ([Light.focusedBy]): kept as it is mixed, and refused by whoever
 * focused it already ([IncomingBeams]); and no light carrying more than [Light.MOST].
 */
class LightFocusCheck : FunSpec({

    val first = BlockPos(0, 0, 0)
    val second = BlockPos(5, 0, 0)

    test("mixed light remembers every emitter that focused either part") {
        val mixed = Light(Light.FULL, RimeColour.WHITE, focusedBy = setOf(first)) + Light(Light.FULL, RimeColour.WHITE, focusedBy = setOf(second))
        check(mixed.focusedBy == setOf(first, second)) { "mixed light remembered ${mixed.focusedBy}" }
        check(mixed.wasFocusedByAnyOf(setOf(second))) { "mixed light forgot an emitter that focused one part" }
    }

    test("light adds up to the most anything carries and no further") {
        val strongest = Light(Light.MOST, RimeColour.WHITE) + Light(Light.MOST, RimeColour.WHITE)
        check(strongest.intensity == Light.MOST) { "two of the strongest lights together carried ${strongest.intensity}" }
    }

    test("beams arriving leave out only those focused by one refused") {
        val arriving = IncomingBeams()
        arriving.take(first, Direction.EAST, Light(Light.FULL, RimeColour.WHITE, focusedBy = setOf(first)), diffuse = false, until = 1)
        arriving.take(second, Direction.EAST, Light(Light.FULL, RimeColour.WHITE, focusedBy = setOf(second)), diffuse = false, until = 1)
        check(arriving.lightAt(now = 0)?.intensity == Light.FULL * 2) { "both beams together were not two full lights" }
        check(arriving.lightAt(now = 0, refusing = setOf(first))?.focusedBy == setOf(second)) { "refusing one emitter's light left the wrong beam" }
        check(arriving.lightAt(now = 0, refusing = setOf(first, second)) == null) { "refusing both emitters' light left some" }
    }
})
