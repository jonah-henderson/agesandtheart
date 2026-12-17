package co.voik.agesandtheart.client

import co.voik.agesandtheart.location
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.animation.AnimationDefinition
import net.minecraft.client.animation.KeyframeAnimation
import net.minecraft.client.model.EntityModel
import net.minecraft.client.model.geom.builders.PartDefinition
import net.minecraft.resources.Identifier
import net.minecraft.world.entity.HumanoidArm

/** The astrite golem ([AstriteGolemShape]), in the body alone, or in its head or some of its charge lights alone, all moving as one. */
class AstriteGolemModel private constructor(private val shows: (String) -> Boolean) : EntityModel<AstriteGolemRenderState>(
    AstriteGolemShape.createLayer().apply { mesh -> mesh.also { it.root.keepOnly(shows) } }.bakeRoot(),
) {
    private val golem = root().getChild("golem")
    private val hips = golem.getChild("hips")
    private val pelvis = hips.getChild("pelvis")
    private val torso = pelvis.getChild("torso")
    private val head = torso.getChild("neck").getChild("head")
    private val holdingArm = torso.getChild(AstriteGolemShape.HOLDING_ARM)

    private val walk = Movement(AstriteGolemShape.WALK)
    private val run = Movement(AstriteGolemShape.RUN)
    private val idle = Movement(AstriteGolemShape.IDLE)
    private val rest = Movement(AstriteGolemShape.REST)
    private val strikeHeld = Movement(AstriteGolemShape.STRIKE_HELD)
    private val strikeBare = Movement(AstriteGolemShape.STRIKE_BARE)
    private val fire = Movement(AstriteGolemShape.FIRE)

    override fun setupAnim(state: AstriteGolemRenderState) {
        super.setupAnim(state)
        val awake = 1f - state.rested
        head.yRot = Math.toRadians((state.yRot * awake).toDouble()).toFloat()
        head.xRot = Math.toRadians((state.xRot * awake).toDouble()).toFloat()
        walk.at(state.strides, state.moving * (1f - state.running) * awake)
        run.at(state.strides, state.moving * state.running * awake)
        idle.animation.apply((state.ageInTicks * MILLIS_A_TICK).toLong(), (1f - state.moving) * awake)
        rest.at(state.rested, 1f)
        val strike = if (state.heldItem.isEmpty) strikeBare else strikeHeld
        strike.animation.apply(state.striking, state.ageInTicks)
        fire.animation.apply(state.firing, state.ageInTicks)
    }

    /** Moves [poseStack] to where its hand closes on what it holds. */
    fun translateToGrasp(poseStack: PoseStack) {
        for (part in listOf(root(), golem, hips, pelvis, torso, holdingArm)) part.translateAndRotate(poseStack)
        val grasp = AstriteGolemShape.GRASP.scale(1.0 / PIXELS_A_BLOCK)
        poseStack.translate(grasp.x, grasp.y, grasp.z)
    }

    /** One of its animations, which can be held [at] a share of its length as well as played. */
    private inner class Movement(private val definition: AnimationDefinition) {
        val animation: KeyframeAnimation = definition.bake(root())

        fun at(share: Float, scale: Float) {
            if (scale <= 0f) return
            animation.apply((share * definition.lengthInSeconds * MILLIS_A_SECOND).toLong(), scale)
        }
    }

    companion object {
        val TEXTURE: Identifier = "textures/entity/astrite_golem.png".location()
        val GLOW_TEXTURE: Identifier = "textures/entity/astrite_golem_glow.png".location()
        val HOLDS_IN: HumanoidArm =
            if (AstriteGolemShape.HOLDING_ARM == "left_arm") HumanoidArm.LEFT else HumanoidArm.RIGHT

        /** How many stages its charge lights in, up its back and over its arms and shoulders. */
        const val CHARGE_STAGES = 5
        private const val CHARGE = "charge_"
        private const val MILLIS_A_TICK = 50f
        private const val MILLIS_A_SECOND = 1000f
        private const val PIXELS_A_BLOCK = 16.0

        fun body() = AstriteGolemModel { !it.startsWith(CHARGE) }

        fun head() = AstriteGolemModel { it == "head" }

        fun chargeLights() = AstriteGolemModel { it.startsWith(CHARGE) }

        /** The lights of one [stage] of its charge, counted from 1. */
        fun chargeLights(stage: Int) = AstriteGolemModel { it.startsWith("$CHARGE$stage") }

        /** Takes the cubes off every part [shows] does not name, leaving the parts for the animations to move. */
        private fun PartDefinition.keepOnly(shows: (String) -> Boolean) {
            for (name in children.map { it.key }) {
                val part = if (shows(name)) getChild(name) else clearChild(name)
                part.keepOnly(shows)
            }
        }
    }
}
