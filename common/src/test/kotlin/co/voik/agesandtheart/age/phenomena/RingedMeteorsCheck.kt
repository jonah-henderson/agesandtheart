package co.voik.agesandtheart.age.phenomena

import co.voik.agesandtheart.NEEDS_REGISTRIES
import co.voik.agesandtheart.ShippedCorpus
import co.voik.agesandtheart.age.aspect.Aspect
import co.voik.agesandtheart.age.aspect.Claim
import co.voik.agesandtheart.age.aspect.Phenomena
import co.voik.agesandtheart.age.aspect.Phenomenon
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec

/**
 * Meteors in a ringed Age break away from its rings, written or not, but for meteors written everywhere
 * (`Happenings.ringsShedding`).
 */
@Tags(NEEDS_REGISTRIES)
class RingedMeteorsCheck : FunSpec({

    fun composed(vararg pages: String) = ShippedCorpus.resolved(SEED, *pages).composition

    fun shedding(vararg pages: String) = Happenings.ringsShedding(composed(*pages), SEED)

    fun meteorsClaim(vararg pages: String) =
        Phenomena.claimFor(composed(*pages).optionsFor(Aspect.PHENOMENA, 0), Phenomenon.METEORS)

    test("a ringed Age's written meteors break away from its rings") {
        check(meteorsClaim("meteors", "planetary_rings") != null) { "'meteors planetary_rings' wrote no meteors" }
        check(shedding("meteors", "planetary_rings") != null) { "written meteors in a ringed Age came from anywhere" }
    }

    test("meteors written everywhere fall from anywhere, rings or not") {
        val claim = meteorsClaim("meteors", "everywhere", "planetary_rings")
        check(claim?.everywhere == true) { "'meteors everywhere' was not kept as everywhere: $claim" }
        val shed = shedding("meteors", "everywhere", "planetary_rings")
        check(shed == null) { "meteors written everywhere came from the rings" }
    }

    test("an Age with no rings sheds nothing") {
        check(shedding("meteors") == null) { "meteors in an Age with no rings had rings to come from" }
    }

    test("everywhere is kept in a claim's spelling, and an old spelling reads as not everywhere") {
        val claim = Claim(Phenomenon.METEORS.key, everywhere = true)
        check(claim.spelled() == "${Phenomenon.METEORS.key}[everywhere]") { "spelled ${claim.spelled()}" }
        check(Claim.read(claim.spelled()) == claim) { "read back as ${Claim.read(claim.spelled())}" }
        check(!Claim.read(Phenomenon.METEORS.key).everywhere) { "a claim spelled without it read as everywhere" }
    }
})

private const val SEED = 7L
