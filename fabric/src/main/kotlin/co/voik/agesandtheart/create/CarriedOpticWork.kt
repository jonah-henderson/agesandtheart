package co.voik.agesandtheart.create

import co.voik.agesandtheart.compat.CarriedStructures
import co.voik.agesandtheart.client.CarriedShines
import co.voik.agesandtheart.optics.CarriedOptic
import co.voik.agesandtheart.optics.Optics
import com.zurrtum.create.api.behaviour.movement.MovementBehaviour
import com.zurrtum.create.content.contraptions.behaviour.MovementContext
import com.zurrtum.create.content.trains.entity.CarriageContraption
import net.minecraft.server.level.ServerLevel

/**
 * Emitters, dispersion lenses and capacitors at work on a moving contraption of Create's, as its drills and saws are ([CarriedOptic]).
 * Contraption controls switch them off as they do those, and setting the contraption down puts them out. So does
 * a carriage being part way through a portal, when nothing of Create's on it works either.
 *
 * Loaded only with Create Fly installed.
 */
object CarriedOpticWork : MovementBehaviour() {

    fun makeKnown() {
        for (optic in listOf(Optics.EMITTER, Optics.DISPERSION_LENS, Optics.CAPACITOR)) REGISTRY.register(optic, this)
    }

    override fun tick(context: MovementContext) {
        if (context.disabled) return
        val carrier = context.contraption.entity
        val level = context.world as? ServerLevel ?: return CarriedShines.tick(carrier, context.localPos)
        val structure = CarriedStructures.carriedBy(carrier) ?: return
        val carriage = context.contraption as? CarriageContraption
        val isPartWayThroughAPortal = carriage?.notInPortal() == false
        if (isPartWayThroughAPortal) putOut(context) else opticOf(context)?.tick(level, structure)
    }

    /** So that one going through a portal is told, and puts its light out. */
    override fun mustTickWhileDisabled(): Boolean = true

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
