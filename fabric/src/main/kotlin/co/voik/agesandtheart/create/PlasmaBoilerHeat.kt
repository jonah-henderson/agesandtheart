package co.voik.agesandtheart.create

import co.voik.agesandtheart.content.Plasma
import com.zurrtum.create.api.boiler.BoilerHeater

/**
 * Plasma heats a boiler as hot as a blaze burner fed a blaze cake does, but only plasma out in the open: contained
 * plasma is kept for our own machines, and heats nothing of Create's.
 *
 * Loaded only with Create Fly installed.
 */
object PlasmaBoilerHeat {
    /** A seething blaze burner's heat, the most a boiler takes. */
    private const val SEETHING = 2.0f

    fun makeKnown() {
        for (plasma in listOf(Plasma.SEA, Plasma.UNSTABLE)) BoilerHeater.REGISTRY.register(plasma) { _, _, _ -> SEETHING }
    }
}
