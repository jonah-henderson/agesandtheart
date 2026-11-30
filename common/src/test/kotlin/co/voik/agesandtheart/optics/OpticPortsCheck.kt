package co.voik.agesandtheart.optics

import io.kotest.core.spec.style.FunSpec
import net.minecraft.core.Direction
import org.joml.Vector3f

/** That the faces a splitter or merger is drawn and fizzles by are the ones light goes through ([OpticPorts]). */
class OpticPortsCheck : FunSpec({
    val faceSets = ReflectorBlock.Mirror.entries

    test("a splitter takes light only at its straight face, and sends it out of the face opposite and its turned face") {
        for (faces in faceSets) {
            val ports = OpticPorts.ofSplitter(faces)
            for (travelling in Direction.entries) {
                val turnsOut = travelling.opposite == faces.first
                check(OpticPorts.takesLightFrom(ports, travelling) == turnsOut) { "$faces travelling $travelling" }
            }
            check(ports.filterNot { it.takesIn }.map { it.face }.toSet() == setOf(faces.first.opposite, faces.second)) { "$faces sends out of ${ports}" }
        }
    }

    test("a merger sends light out of its straight face, and takes it at two inputs in its plane") {
        for (faces in faceSets) for (inverted in listOf(false, true)) for (focusing in Focusing.entries) {
            val ports = OpticPorts.ofMerger(faces, inverted, focusing)
            val inputs = ports.filter { it.takesIn }.map { it.face }
            val outputs = ports.filterNot { it.takesIn }.map { it.face }
            check(outputs == listOf(faces.first)) { "$faces sends out of $ports" }
            check(inputs.distinct().size == 2 && faces.first !in inputs) { "$faces $focusing takes light at $inputs" }
            check(inputs.none { it.axis == faces.pivot }) { "$faces $focusing takes light off its plane at $inputs" }
        }
    }

    test("a merger saved before it had a T takes light where it did: opposite its straight face, and its turned face") {
        for (faces in faceSets) {
            val focusing = BeamMergerBlock.focusingOf(faces, inverted = false, across = false)
            val inputs = BeamMergerBlock.inputsOf(faces, inverted = false, focusing).toSet()
            check(inputs == setOf(faces.first.opposite, faces.second)) { "$faces now takes light at $inputs" }
        }
    }

    test("using a merger goes from the T to the left L, the right L and round, and its output stays") {
        val round = listOf(Focusing.ACROSS, Focusing.LEFT, Focusing.RIGHT, Focusing.ACROSS)
        check(round.zipWithNext().all { (from, to) -> from.next(back = false) == to && to.next(back = true) == from })
        for (faces in faceSets) for (inverted in listOf(false, true)) for (focusing in Focusing.entries) {
            val set = BeamMergerBlock.facesFor(faces, inverted, focusing)
            val readBack = BeamMergerBlock.focusingOf(set, inverted, across = focusing == Focusing.ACROSS)
            check(set.first == faces.first && readBack == focusing) { "$faces set to $focusing reads as $readBack" }
        }
    }

    test("a merger's left is the placer's, looking out along its output with the handle up") {
        check(BeamMergerBlock.leftOf(ReflectorBlock.Mirror.SOUTH_EAST, inverted = false) == Direction.EAST)
        check(BeamMergerBlock.leftOf(ReflectorBlock.Mirror.SOUTH_EAST, inverted = true) == Direction.WEST)
        val left = BeamMergerBlock.inputsOf(ReflectorBlock.Mirror.SOUTH_EAST, inverted = false, Focusing.LEFT).toSet()
        check(left == setOf(Direction.NORTH, Direction.EAST)) { "a left L facing south takes light at $left" }
    }

    test("a housed optic's handle and output are drawn where its faces put them") {
        fun nearest(vector: Vector3f) = Direction.getApproximateNearest(vector.x, vector.y, vector.z)
        for (faces in faceSets) for (inverted in listOf(false, true)) {
            val handle = ReflectorBlock.handleAt(faces.pivot, inverted)
            val turn = housedOrientation(faces.first, handle)
            val drawnHandle = nearest(turn.transform(Vector3f(Direction.UP.unitVec3f)))
            val drawnOutput = nearest(turn.transform(Vector3f(Direction.SOUTH.unitVec3f)))
            check(drawnHandle == handle && drawnOutput == faces.first) { "$faces drew $drawnHandle and $drawnOutput" }
        }
    }
})
