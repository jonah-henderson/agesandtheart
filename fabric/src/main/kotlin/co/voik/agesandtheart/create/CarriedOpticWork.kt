package co.voik.agesandtheart.create

import co.voik.agesandtheart.compat.CarriedStructures
import co.voik.agesandtheart.client.CarriedShines
import co.voik.agesandtheart.optics.CarriedOptic
import co.voik.agesandtheart.optics.Optics
import com.zurrtum.create.api.behaviour.movement.MovementBehaviour
import com.zurrtum.create.content.contraptions.behaviour.MovementContext
import net.minecraft.server.level.ServerLevel

/**
 * Emitters and dispersion lenses at work on a moving contraption of Create's, as its drills and saws are ([CarriedOptic]).
 * Contraption controls switch them off as they do those, and setting the contraption down puts them out.
 *
 * Loaded only with Create Fly installed.
 */
object CarriedOpticWork : MovementBehaviour() {

    fun makeKnown() {
        for (optic in listOf(Optics.EMITTER, Optics.DISPERSION_LENS)) REGISTRY.register(optic, this)
    }

    override fun tick(context: MovementContext) {
        val carrier = context.contraption.entity
        val level = context.world as? ServerLevel ?: return CarriedShines.tick(carrier, context.localPos)
        val structure = CarriedStructures.carriedBy(carrier) ?: return
        opticOf(context)?.tick(level, structure)
    }

    override fun onDisabledByControls(context: MovementContext) {
        super.onDisabledByControls(context)
        putOut(context)
    }

    override fun stopMoving(context: MovementContext) = putOut(context)

    private fun putOut(context: MovementContext) {
        val level = context.world as? ServerLevel ?: return
        val structure = CarriedStructures.carriedBy(context.contraption.entity) ?: return
        (context.temporaryData as? CarriedOptic)?.putOut(level, structure)
    }

    /** What it is doing, kept by Create with the block for as long as it is carried, and never saved. */
    private fun opticOf(context: MovementContext): CarriedOptic? =
        context.temporaryData as? CarriedOptic ?: CarriedOptic.of(context.state, context.localPos).also { context.temporaryData = it }
}
