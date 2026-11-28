package co.voik.agesandtheart.optics

import io.kotest.core.spec.style.FunSpec
import net.minecraft.core.Direction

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

    test("a merger takes light at the face opposite its straight face and at its turned face, and sends it out of its straight face") {
        for (faces in faceSets) {
            val ports = OpticPorts.ofMerger(faces)
            for (travelling in Direction.entries) {
                val comesIn = travelling == faces.first || travelling == faces.second.opposite
                check(OpticPorts.takesLightFrom(ports, travelling) == comesIn) { "$faces travelling $travelling" }
            }
            check(ports.filterNot { it.takesIn }.map { it.face } == listOf(faces.first)) { "$faces sends out of ${ports}" }
        }
    }
})
