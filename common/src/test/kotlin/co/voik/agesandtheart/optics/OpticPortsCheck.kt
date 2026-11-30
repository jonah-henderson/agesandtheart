package co.voik.agesandtheart.optics

import io.kotest.core.spec.style.FunSpec
import net.minecraft.core.Direction
import org.joml.Vector3f

/** That the faces a splitter or merger fizzles by are the ones light goes through ([OpticPorts], [TurningFocusers]). */
class OpticPortsCheck : FunSpec({
    val faceSets = ReflectorBlock.Mirror.entries
    val bothWays = listOf(false, true)

    fun turningFaces(faces: ReflectorBlock.Mirror, inverted: Boolean, fixedFacesAway: Boolean, focusing: Focusing) =
        TurningFocusers.facesOf(faces, TurningFocusers.leftOf(faces, inverted, fixedFacesAway), focusing)

    fun focusingSaved(faces: ReflectorBlock.Mirror, fixedFacesAway: Boolean, across: Boolean): Focusing =
        TurningFocusers.focusingOf(faces, TurningFocusers.leftOf(faces, inverted = false, fixedFacesAway), across)

    test("a splitter takes light only at its straight face, and sends it out of two faces in its plane") {
        for (faces in faceSets) for (inverted in bothWays) for (focusing in Focusing.entries) {
            val ports = OpticPorts.ofSplitter(faces, turningFaces(faces, inverted, fixedFacesAway = false, focusing))
            for (travelling in Direction.entries) {
                val cameInByTheInput = travelling.opposite == faces.first
                val takes = OpticPorts.takesLightFrom(ports, travelling)
                check(takes == cameInByTheInput) { "$faces travelling $travelling" }
            }
            val outputs = ports.filterNot { it.takesIn }.map { it.face }
            check(outputs.distinct().size == 2 && faces.first !in outputs) { "$faces $focusing sends out of $outputs" }
            check(outputs.none { it.axis == faces.pivot }) { "$faces $focusing sends light off its plane at $outputs" }
        }
    }

    test("a merger sends light out of its straight face, and takes it at two inputs in its plane") {
        for (faces in faceSets) for (inverted in bothWays) for (focusing in Focusing.entries) {
            val ports = OpticPorts.ofMerger(faces, turningFaces(faces, inverted, fixedFacesAway = true, focusing))
            val inputs = ports.filter { it.takesIn }.map { it.face }
            val outputs = ports.filterNot { it.takesIn }.map { it.face }
            check(outputs == listOf(faces.first)) { "$faces sends out of $ports" }
            check(inputs.distinct().size == 2 && faces.first !in inputs) { "$faces $focusing takes light at $inputs" }
            check(inputs.none { it.axis == faces.pivot }) { "$faces $focusing takes light off its plane at $inputs" }
        }
    }

    test("a splitter or merger saved before it had a T works where it did, opposite its straight face and its side") {
        for (faces in faceSets) for (fixedFacesAway in bothWays) {
            val focusing = focusingSaved(faces, fixedFacesAway, across = false)
            val turning = turningFaces(faces, inverted = false, fixedFacesAway, focusing).toSet()
            check(turning == setOf(faces.first.opposite, faces.second)) { "$faces now works at $turning" }
        }
    }

    test("using a splitter or merger goes from the T to the left L, the right L and round, its straight face staying") {
        val round = listOf(Focusing.ACROSS, Focusing.LEFT, Focusing.RIGHT, Focusing.ACROSS)
        check(round.zipWithNext().all { (from, to) -> from.next(back = false) == to && to.next(back = true) == from })
        for (faces in faceSets) for (inverted in bothWays) for (fixedFacesAway in bothWays) {
            val left = TurningFocusers.leftOf(faces, inverted, fixedFacesAway)
            for (focusing in Focusing.entries) {
                val set = TurningFocusers.facesFor(faces, left, focusing)
                val readBack = TurningFocusers.focusingOf(set, left, across = focusing == Focusing.ACROSS)
                check(set.first == faces.first && readBack == focusing) { "$faces set to $focusing reads as $readBack" }
            }
        }
    }

    test("the left of a splitter or merger is the placer's, with the handle up") {
        val outputSouth = ReflectorBlock.Mirror.SOUTH_EAST
        check(TurningFocusers.leftOf(outputSouth, inverted = false, fixedFacesAway = true) == Direction.EAST)
        check(TurningFocusers.leftOf(outputSouth, inverted = true, fixedFacesAway = true) == Direction.WEST)
        val mergerL = turningFaces(outputSouth, inverted = false, fixedFacesAway = true, Focusing.LEFT).toSet()
        check(mergerL == setOf(Direction.NORTH, Direction.EAST)) { "a left L merger facing south takes at $mergerL" }
        val inputSouth = ReflectorBlock.Mirror.SOUTH_EAST
        check(TurningFocusers.leftOf(inputSouth, inverted = false, fixedFacesAway = false) == Direction.WEST)
        val splitterL = turningFaces(inputSouth, inverted = false, fixedFacesAway = false, Focusing.LEFT).toSet()
        check(splitterL == setOf(Direction.NORTH, Direction.WEST)) { "a left L splitter fed from south: $splitterL" }
    }

    test("a housed optic's handle and straight face are drawn where its faces put them") {
        fun nearest(vector: Vector3f) = Direction.getApproximateNearest(vector.x, vector.y, vector.z)
        for (faces in faceSets) for (inverted in bothWays) {
            val handle = ReflectorBlock.handleAt(faces.pivot, inverted)
            val turn = housedOrientation(faces.first, handle)
            val drawnHandle = nearest(turn.transform(Vector3f(Direction.UP.unitVec3f)))
            val drawnStraight = nearest(turn.transform(Vector3f(Direction.SOUTH.unitVec3f)))
            val drawnRight = drawnHandle == handle && drawnStraight == faces.first
            check(drawnRight) { "$faces drew $drawnHandle and $drawnStraight" }
        }
    }
})
