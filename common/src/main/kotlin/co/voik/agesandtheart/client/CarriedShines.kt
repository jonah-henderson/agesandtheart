package co.voik.agesandtheart.client

import co.voik.agesandtheart.compat.CarriedBlocksView
import co.voik.agesandtheart.compat.CarriedStructure
import co.voik.agesandtheart.compat.CarriedStructures
import co.voik.agesandtheart.optics.AimedLaser
import co.voik.agesandtheart.optics.AimedRun
import co.voik.agesandtheart.optics.ArmedBeams
import co.voik.agesandtheart.optics.AstriteEmitterBlock
import co.voik.agesandtheart.optics.CarriedOptic
import co.voik.agesandtheart.optics.CarriedShine
import co.voik.agesandtheart.optics.CarriedShinePayload
import co.voik.agesandtheart.optics.Cone
import co.voik.agesandtheart.optics.Dispersion
import co.voik.agesandtheart.optics.DispersionLensBlock
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3

/**
 * The light of the emitters and lenses carried by contraptions, as the server last told of it. A laser is followed here
 * afresh each frame, from where its contraption is in that frame, so it stays on what it shines at however fast it turns.
 */
object CarriedShines {
    private data class Place(val carrier: Int, val at: BlockPos)

    /** What was last heard of one optic, one and the same for as long as it shines, which its hum is kept by. */
    private class Told(val level: ClientLevel, var shine: CarriedShine, var heardAt: Long) {
        fun isStale(): Boolean = level !== Minecraft.getInstance().level || level.gameTime - heardAt > CarriedOptic.FORGOTTEN_AFTER
    }

    /** An optic shining now, with what it is part of where that is at the moment asked for. */
    private class Shining(val level: ClientLevel, val structure: CarriedStructure, val at: BlockPos, val state: BlockState, val shine: CarriedShine) {
        fun laser(moment: Float): List<AimedRun> =
            if (state.block !is AstriteEmitterBlock) emptyList()
            else AimedLaser.trace(level, structure, at, state.getValue(AstriteEmitterBlock.FACING), shine.light(), moment).runs

        fun cone(): Cone? =
            if (state.block !is DispersionLensBlock) null else Dispersion.coneOf(structure, at, state, Dispersion.dispersed(shine.light()))
    }

    private val told = HashMap<Place, Told>()

    fun heard(payload: CarriedShinePayload) {
        told.values.removeIf(Told::isStale)
        val level = Minecraft.getInstance().level ?: return
        val place = Place(payload.carrier, payload.at)
        val shine = payload.shine
        if (shine == null) {
            told.remove(place)
            return
        }
        val heard = told.getOrPut(place) { Told(level, shine, level.gameTime) }
        heard.shine = shine
        heard.heardAt = level.gameTime
    }

    private fun shiningAt(place: Place, moment: Float = CarriedStructures.NOW): Shining? {
        val heard = told[place]?.takeUnless(Told::isStale) ?: return null
        val carrier = heard.level.getEntity(place.carrier) ?: return null
        val structure = CarriedStructures.carriedBy(carrier, moment) ?: return null
        return Shining(heard.level, structure, place.at, CarriedBlocksView(structure).getBlockState(place.at), heard.shine)
    }

    fun submit(poseStack: PoseStack, collector: SubmitNodeCollector, camera: Vec3) {
        if (told.isEmpty()) return
        // What is told of is in the player's own level, and a linking panel may be drawing another.
        if (!LevelBeingDrawn.isThePlayersOwn()) return
        val moment = Minecraft.getInstance().deltaTracker.getGameTimeDeltaPartialTick(false)
        for (place in told.keys.toList()) {
            val shining = shiningAt(place, moment) ?: continue
            val seed = place.hashCode().toLong()
            BeamDrawing.submitAimed(poseStack, collector, shining.laser(moment), camera, shining.level.gameTime, moment, seed)
            shining.cone()?.let { submitCone(poseStack, collector, shining, it, camera) }
        }
    }

    private fun submitCone(poseStack: PoseStack, collector: SubmitNodeCollector, shining: Shining, cone: Cone, camera: Vec3) {
        LensShine.submit(
            poseStack, collector,
            front = cone.origin.subtract(camera),
            forward = cone.forward,
            opened = shining.state.getValue(DispersionLensBlock.APERTURE).toDouble() / (Dispersion.APERTURES - 1),
            spread = cone.spread,
            length = Dispersion.throwLengthOf(shining.level, cone),
            tint = shining.shine.colour.tint,
            cameraFromOrigin = Vec3.ZERO,
        )
    }

    /** The sparks and hum of a laser armed on board, each client tick of the optic at [at] carried by [carrier]. */
    fun tick(carrier: Entity, at: BlockPos) {
        val place = Place(carrier.id, at)
        val shining = shiningAt(place) ?: return
        val laser = shining.laser(CarriedStructures.NOW)
        ArmedBeams.sparkAlong(shining.level, laser, shining.level.getRandom())
        LaserHums.tick(told.getValue(place), laser) { shiningAt(place)?.laser(CarriedStructures.NOW).orEmpty() }
    }
}
