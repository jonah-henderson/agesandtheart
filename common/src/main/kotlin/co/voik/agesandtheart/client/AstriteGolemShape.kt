package co.voik.agesandtheart.client

import net.minecraft.client.animation.AnimationChannel
import net.minecraft.client.animation.AnimationChannel.Interpolations.CATMULLROM
import net.minecraft.client.animation.AnimationChannel.Interpolations.LINEAR
import net.minecraft.client.animation.AnimationDefinition
import net.minecraft.client.animation.Keyframe
import net.minecraft.client.animation.KeyframeAnimations
import net.minecraft.client.model.geom.PartPose
import net.minecraft.client.model.geom.builders.CubeDeformation
import net.minecraft.client.model.geom.builders.CubeListBuilder
import net.minecraft.client.model.geom.builders.LayerDefinition
import net.minecraft.client.model.geom.builders.MeshDefinition
import net.minecraft.world.phys.Vec3

/**
 * The astrite golem's bones, cubes and animations. Written by scripts/golem/astrite_golem_shape.py from its Blockbench
 * project: change that and run it again, rather than this.
 */
internal object AstriteGolemShape {

    /** The arm that holds what it was given, and where its hand closes, from that arm's shoulder. */
    const val HOLDING_ARM = "left_arm"
    val GRASP = Vec3(1.5, 14.0, -3.0)

    fun createLayer(): LayerDefinition {
        val mesh = MeshDefinition()
        val root = mesh.root
        val golem = root.addOrReplaceChild(
            "golem",
            CubeListBuilder.create(),
            PartPose.offset(0f, 24f, 0f),
        )
        val hips = golem.addOrReplaceChild(
            "hips",
            CubeListBuilder.create(),
            PartPose.offset(0f, -24f, 0f),
        )
        val pelvis = hips.addOrReplaceChild(
            "pelvis",
            CubeListBuilder.create()
                .texOffs(40, 26).addBox(-6f, -4f, -5f, 12f, 3f, 10f)
                .texOffs(60, 0).addBox(-5f, -1f, -4f, 10f, 1f, 8f),
            PartPose.offset(0f, 0f, 0f),
        )
        val torso = pelvis.addOrReplaceChild(
            "torso",
            CubeListBuilder.create()
                .texOffs(0, 0).addBox(-8f, -12f, -7f, 16f, 12f, 14f),
            PartPose.offset(0f, -4f, 0f),
        )
        torso.addOrReplaceChild(
            "torso_turned_1",
            CubeListBuilder.create()
                .texOffs(46, 79).addBox(-6f, -6f, -7f, 6f, 5f, 7f),
            turnedPose(0f, -5f, -1.5f, 0f, 7.5f, 0f),
        )
        torso.addOrReplaceChild(
            "torso_turned_2",
            CubeListBuilder.create()
                .texOffs(72, 79).addBox(-8f, -6f, -7f, 6f, 5f, 7f),
            turnedPose(7f, -5f, -0.5f, 0f, -7.5f, 0f),
        )
        torso.addOrReplaceChild(
            "torso_turned_3",
            CubeListBuilder.create()
                .texOffs(0, 80).addBox(-8f, -1f, -7f, 6f, 4f, 7f),
            turnedPose(7f, -4f, 0f, 0f, -7.5f, 0f),
        )
        torso.addOrReplaceChild(
            "torso_turned_4",
            CubeListBuilder.create()
                .texOffs(84, 9).addBox(-6f, -6f, -7f, 6f, 4f, 7f),
            turnedPose(0f, 1f, -1f, 0f, 7.5f, 0f),
        )
        torso.addOrReplaceChild(
            "charge_1",
            CubeListBuilder.create()
                .texOffs(86, 48).addBox(-6f, -2f, -1f, 5f, 2f, 2f)
                .texOffs(86, 56).addBox(1f, -2f, -1f, 5f, 2f, 2f),
            PartPose.offset(0f, -2f, 7f),
        )
        torso.addOrReplaceChild(
            "charge_2",
            CubeListBuilder.create()
                .texOffs(86, 44).addBox(-6f, -2f, -0.25f, 5f, 2f, 2f)
                .texOffs(86, 52).addBox(1f, -2f, -0.5f, 5f, 2f, 2f),
            PartPose.offset(0f, -5f, 7f),
        )
        torso.addOrReplaceChild(
            "charge_3",
            CubeListBuilder.create()
                .texOffs(22, 60).addBox(1f, -2f, 0f, 5f, 2f, 2f)
                .texOffs(86, 40).addBox(-6f, -2f, 0f, 5f, 2f, 2f),
            PartPose.offset(0f, -8f, 7f),
        )
        torso.addOrReplaceChild(
            "charge_5",
            CubeListBuilder.create()
                .texOffs(0, 71).addBox(-10f, -2f, -3f, 4f, 2f, 6f)
                .texOffs(26, 80).addBox(6f, -2f, -3f, 4f, 2f, 6f),
            PartPose.offset(0f, -12f, 0f),
        )
        val neck = torso.addOrReplaceChild(
            "neck",
            CubeListBuilder.create()
                .texOffs(84, 20).addBox(-3f, -2f, -3f, 6f, 2f, 6f),
            PartPose.offset(0f, -12f, 0f),
        )
        neck.addOrReplaceChild(
            "head",
            CubeListBuilder.create()
                .texOffs(0, 26).addBox(-5f, -10f, -5f, 10f, 10f, 10f),
            PartPose.offset(0f, -1f, 0f),
        )
        val leftArm = torso.addOrReplaceChild(
            "left_arm",
            CubeListBuilder.create()
                .texOffs(40, 39).addBox(-1f, -2f, -3f, 5f, 19f, 6f),
            PartPose.offset(9f, -8f, 0f),
        )
        leftArm.addOrReplaceChild(
            "charge_4_left",
            CubeListBuilder.create()
                .texOffs(84, 28).addBox(-1f, -2f, -2f, 4f, 2f, 4f),
            PartPose.offset(0f, -2f, 0f),
        )
        val rightArm = torso.addOrReplaceChild(
            "right_arm",
            CubeListBuilder.create()
                .texOffs(0, 46).addBox(-4f, -2f, -3f, 5f, 19f, 6f),
            PartPose.offset(-9f, -8f, 0f),
        )
        rightArm.addOrReplaceChild(
            "charge_4_right",
            CubeListBuilder.create()
                .texOffs(86, 34).addBox(-3f, -2f, -2f, 4f, 2f, 4f),
            PartPose.offset(0f, -2f, 0f),
        )
        val leftThigh = hips.addOrReplaceChild(
            "left_thigh",
            CubeListBuilder.create()
                .texOffs(22, 64).addBox(-3f, 0f, -3f, 6f, 10f, 6f)
                .texOffs(46, 64).addBox(-2f, 2f, -2f, 4f, 10f, 4f),
            PartPose.offset(4f, 0f, 0f),
        )
        leftThigh.addOrReplaceChild(
            "left_shin",
            CubeListBuilder.create()
                .texOffs(62, 59).addBox(-3f, 0f, -3f, 6f, 14f, 6f, CubeDeformation(-0.02f)),
            PartPose.offset(0f, 10f, 0f),
        )
        val rightThigh = hips.addOrReplaceChild(
            "right_thigh",
            CubeListBuilder.create()
                .texOffs(60, 9).addBox(-3f, 0f, -3f, 6f, 10f, 6f)
                .texOffs(22, 46).addBox(-2f, 2f, -2f, 4f, 10f, 4f),
            PartPose.offset(-4f, 0f, 0f),
        )
        rightThigh.addOrReplaceChild(
            "right_shin",
            CubeListBuilder.create()
                .texOffs(62, 39).addBox(-3f, 0f, -3f, 6f, 14f, 6f, CubeDeformation(-0.02f)),
            PartPose.offset(0f, 10f, 0f),
        )
        return LayerDefinition.create(mesh, 128, 128)
    }

    val WALK: AnimationDefinition = AnimationDefinition.Builder.withLength(1f)
        .looping()
        .addAnimation("hips", position(
            Keyframe(0f, KeyframeAnimations.posVec(0.278f, -1.616f, 0f), LINEAR),
            Keyframe(0.05f, KeyframeAnimations.posVec(0f, -1.75f, 0f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.posVec(-0.278f, -1.616f, 0f), LINEAR),
            Keyframe(0.15f, KeyframeAnimations.posVec(-0.529f, -1.266f, 0f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.posVec(-0.728f, -0.834f, 0f), LINEAR),
            Keyframe(0.25f, KeyframeAnimations.posVec(-0.856f, -0.484f, 0f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.posVec(-0.9f, -0.35f, 0f), LINEAR),
            Keyframe(0.35f, KeyframeAnimations.posVec(-0.856f, -0.484f, 0f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.posVec(-0.728f, -0.834f, 0f), LINEAR),
            Keyframe(0.45f, KeyframeAnimations.posVec(-0.529f, -1.266f, 0f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.posVec(-0.278f, -1.616f, 0f), LINEAR),
            Keyframe(0.55f, KeyframeAnimations.posVec(0f, -1.75f, 0f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.posVec(0.278f, -1.616f, 0f), LINEAR),
            Keyframe(0.65f, KeyframeAnimations.posVec(0.529f, -1.266f, 0f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.posVec(0.728f, -0.834f, 0f), LINEAR),
            Keyframe(0.75f, KeyframeAnimations.posVec(0.856f, -0.484f, 0f), LINEAR),
            Keyframe(0.8f, KeyframeAnimations.posVec(0.9f, -0.35f, 0f), LINEAR),
            Keyframe(0.85f, KeyframeAnimations.posVec(0.856f, -0.484f, 0f), LINEAR),
            Keyframe(0.9f, KeyframeAnimations.posVec(0.728f, -0.834f, 0f), LINEAR),
            Keyframe(0.95f, KeyframeAnimations.posVec(0.529f, -1.266f, 0f), LINEAR),
            Keyframe(1f, KeyframeAnimations.posVec(0.278f, -1.616f, 0f), LINEAR),
        ))
        .addAnimation("right_thigh", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(-35.402f, 0f, 0.712f), LINEAR),
            Keyframe(0.05f, KeyframeAnimations.degreeVec(-37.42f, 0f, 0f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(-34.961f, 0f, -0.712f), LINEAR),
            Keyframe(0.15f, KeyframeAnimations.degreeVec(-29.555f, 0f, -1.333f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.degreeVec(-25.96f, 0f, -1.8f), LINEAR),
            Keyframe(0.25f, KeyframeAnimations.degreeVec(-22.773f, 0f, -2.085f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(-20.819f, 0f, -2.179f), LINEAR),
            Keyframe(0.35f, KeyframeAnimations.degreeVec(-20.089f, 0f, -2.085f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(-19.286f, 0f, -1.8f), LINEAR),
            Keyframe(0.45f, KeyframeAnimations.degreeVec(-17.161f, 0f, -1.333f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.degreeVec(-12.872f, 0f, -0.712f), LINEAR),
            Keyframe(0.55f, KeyframeAnimations.degreeVec(-5.874f, 0f, 0f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(4.84f, 0f, 0.712f), LINEAR),
            Keyframe(0.65f, KeyframeAnimations.degreeVec(-3.964f, 0f, 1.333f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.degreeVec(-19.67f, 0f, 1.8f), LINEAR),
            Keyframe(0.75f, KeyframeAnimations.degreeVec(-38.26f, 0f, 2.085f), LINEAR),
            Keyframe(0.8f, KeyframeAnimations.degreeVec(-52.957f, 0f, 2.179f), LINEAR),
            Keyframe(0.85f, KeyframeAnimations.degreeVec(-56.428f, 0f, 2.085f), LINEAR),
            Keyframe(0.9f, KeyframeAnimations.degreeVec(-49.008f, 0f, 1.8f), LINEAR),
            Keyframe(0.95f, KeyframeAnimations.degreeVec(-42.528f, 0f, 1.333f), LINEAR),
            Keyframe(1f, KeyframeAnimations.degreeVec(-35.402f, 0f, 0.712f), LINEAR),
        ))
        .addAnimation("right_shin", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(17.055f, 0f, 0f), LINEAR),
            Keyframe(0.05f, KeyframeAnimations.degreeVec(27.451f, 0f, 0f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(30.579f, 0f, 0f), LINEAR),
            Keyframe(0.15f, KeyframeAnimations.degreeVec(28.87f, 0f, 0f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.degreeVec(29.963f, 0f, 0f), LINEAR),
            Keyframe(0.25f, KeyframeAnimations.degreeVec(31.693f, 0f, 0f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(35.526f, 0f, 0f), LINEAR),
            Keyframe(0.35f, KeyframeAnimations.degreeVec(41.605f, 0f, 0f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(47.891f, 0f, 0f), LINEAR),
            Keyframe(0.45f, KeyframeAnimations.degreeVec(52.263f, 0f, 0f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.degreeVec(53.025f, 0f, 0f), LINEAR),
            Keyframe(0.55f, KeyframeAnimations.degreeVec(48.737f, 0f, 0f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(37.096f, 0f, 0f), LINEAR),
            Keyframe(0.65f, KeyframeAnimations.degreeVec(56.621f, 0f, 0f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.degreeVec(76.016f, 0f, 0f), LINEAR),
            Keyframe(0.75f, KeyframeAnimations.degreeVec(88.323f, 0f, 0f), LINEAR),
            Keyframe(0.8f, KeyframeAnimations.degreeVec(87.717f, 0f, 0f), LINEAR),
            Keyframe(0.85f, KeyframeAnimations.degreeVec(72.134f, 0f, 0f), LINEAR),
            Keyframe(0.9f, KeyframeAnimations.degreeVec(45.98f, 0f, 0f), LINEAR),
            Keyframe(0.95f, KeyframeAnimations.degreeVec(27.29f, 0f, 0f), LINEAR),
            Keyframe(1f, KeyframeAnimations.degreeVec(17.055f, 0f, 0f), LINEAR),
        ))
        .addAnimation("left_thigh", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(-12.872f, 0f, 0.712f), LINEAR),
            Keyframe(0.05f, KeyframeAnimations.degreeVec(-5.874f, 0f, 0f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(4.84f, 0f, -0.712f), LINEAR),
            Keyframe(0.15f, KeyframeAnimations.degreeVec(-3.964f, 0f, -1.333f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.degreeVec(-19.67f, 0f, -1.8f), LINEAR),
            Keyframe(0.25f, KeyframeAnimations.degreeVec(-38.26f, 0f, -2.085f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(-52.957f, 0f, -2.179f), LINEAR),
            Keyframe(0.35f, KeyframeAnimations.degreeVec(-56.428f, 0f, -2.085f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(-49.008f, 0f, -1.8f), LINEAR),
            Keyframe(0.45f, KeyframeAnimations.degreeVec(-42.528f, 0f, -1.333f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.degreeVec(-35.402f, 0f, -0.712f), LINEAR),
            Keyframe(0.55f, KeyframeAnimations.degreeVec(-37.42f, 0f, 0f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(-34.961f, 0f, 0.712f), LINEAR),
            Keyframe(0.65f, KeyframeAnimations.degreeVec(-29.555f, 0f, 1.333f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.degreeVec(-25.96f, 0f, 1.8f), LINEAR),
            Keyframe(0.75f, KeyframeAnimations.degreeVec(-22.773f, 0f, 2.085f), LINEAR),
            Keyframe(0.8f, KeyframeAnimations.degreeVec(-20.819f, 0f, 2.179f), LINEAR),
            Keyframe(0.85f, KeyframeAnimations.degreeVec(-20.089f, 0f, 2.085f), LINEAR),
            Keyframe(0.9f, KeyframeAnimations.degreeVec(-19.286f, 0f, 1.8f), LINEAR),
            Keyframe(0.95f, KeyframeAnimations.degreeVec(-17.161f, 0f, 1.333f), LINEAR),
            Keyframe(1f, KeyframeAnimations.degreeVec(-12.872f, 0f, 0.712f), LINEAR),
        ))
        .addAnimation("left_shin", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(53.025f, 0f, 0f), LINEAR),
            Keyframe(0.05f, KeyframeAnimations.degreeVec(48.737f, 0f, 0f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(37.096f, 0f, 0f), LINEAR),
            Keyframe(0.15f, KeyframeAnimations.degreeVec(56.621f, 0f, 0f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.degreeVec(76.016f, 0f, 0f), LINEAR),
            Keyframe(0.25f, KeyframeAnimations.degreeVec(88.323f, 0f, 0f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(87.717f, 0f, 0f), LINEAR),
            Keyframe(0.35f, KeyframeAnimations.degreeVec(72.134f, 0f, 0f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(45.98f, 0f, 0f), LINEAR),
            Keyframe(0.45f, KeyframeAnimations.degreeVec(27.29f, 0f, 0f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.degreeVec(17.055f, 0f, 0f), LINEAR),
            Keyframe(0.55f, KeyframeAnimations.degreeVec(27.451f, 0f, 0f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(30.579f, 0f, 0f), LINEAR),
            Keyframe(0.65f, KeyframeAnimations.degreeVec(28.87f, 0f, 0f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.degreeVec(29.963f, 0f, 0f), LINEAR),
            Keyframe(0.75f, KeyframeAnimations.degreeVec(31.693f, 0f, 0f), LINEAR),
            Keyframe(0.8f, KeyframeAnimations.degreeVec(35.526f, 0f, 0f), LINEAR),
            Keyframe(0.85f, KeyframeAnimations.degreeVec(41.605f, 0f, 0f), LINEAR),
            Keyframe(0.9f, KeyframeAnimations.degreeVec(47.891f, 0f, 0f), LINEAR),
            Keyframe(0.95f, KeyframeAnimations.degreeVec(52.263f, 0f, 0f), LINEAR),
            Keyframe(1f, KeyframeAnimations.degreeVec(53.025f, 0f, 0f), LINEAR),
        ))
        .addAnimation("pelvis", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(1f, -5f, -0.68f), LINEAR),
            Keyframe(0.05f, KeyframeAnimations.degreeVec(1f, -4.755f, 0f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(1f, -4.045f, 0.68f), LINEAR),
            Keyframe(0.15f, KeyframeAnimations.degreeVec(1f, -2.939f, 1.293f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.degreeVec(1f, -1.545f, 1.78f), LINEAR),
            Keyframe(0.25f, KeyframeAnimations.degreeVec(1f, 0f, 2.092f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(1f, 1.545f, 2.2f), LINEAR),
            Keyframe(0.35f, KeyframeAnimations.degreeVec(1f, 2.939f, 2.092f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(1f, 4.045f, 1.78f), LINEAR),
            Keyframe(0.45f, KeyframeAnimations.degreeVec(1f, 4.755f, 1.293f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.degreeVec(1f, 5f, 0.68f), LINEAR),
            Keyframe(0.55f, KeyframeAnimations.degreeVec(1f, 4.755f, 0f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(1f, 4.045f, -0.68f), LINEAR),
            Keyframe(0.65f, KeyframeAnimations.degreeVec(1f, 2.939f, -1.293f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.degreeVec(1f, 1.545f, -1.78f), LINEAR),
            Keyframe(0.75f, KeyframeAnimations.degreeVec(1f, 0f, -2.092f), LINEAR),
            Keyframe(0.8f, KeyframeAnimations.degreeVec(1f, -1.545f, -2.2f), LINEAR),
            Keyframe(0.85f, KeyframeAnimations.degreeVec(1f, -2.939f, -2.092f), LINEAR),
            Keyframe(0.9f, KeyframeAnimations.degreeVec(1f, -4.045f, -1.78f), LINEAR),
            Keyframe(0.95f, KeyframeAnimations.degreeVec(1f, -4.755f, -1.293f), LINEAR),
            Keyframe(1f, KeyframeAnimations.degreeVec(1f, -5f, -0.68f), LINEAR),
        ))
        .addAnimation("torso", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(2.722f, 10.5f, 1.088f), LINEAR),
            Keyframe(0.05f, KeyframeAnimations.degreeVec(2.272f, 9.986f, 0f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(2.1f, 8.495f, -1.088f), LINEAR),
            Keyframe(0.15f, KeyframeAnimations.degreeVec(2.272f, 6.172f, -2.069f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.degreeVec(2.722f, 3.245f, -2.848f), LINEAR),
            Keyframe(0.25f, KeyframeAnimations.degreeVec(3.278f, 0f, -3.348f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(3.728f, -3.245f, -3.52f), LINEAR),
            Keyframe(0.35f, KeyframeAnimations.degreeVec(3.9f, -6.172f, -3.348f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(3.728f, -8.495f, -2.848f), LINEAR),
            Keyframe(0.45f, KeyframeAnimations.degreeVec(3.278f, -9.986f, -2.069f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.degreeVec(2.722f, -10.5f, -1.088f), LINEAR),
            Keyframe(0.55f, KeyframeAnimations.degreeVec(2.272f, -9.986f, 0f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(2.1f, -8.495f, 1.088f), LINEAR),
            Keyframe(0.65f, KeyframeAnimations.degreeVec(2.272f, -6.172f, 2.069f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.degreeVec(2.722f, -3.245f, 2.848f), LINEAR),
            Keyframe(0.75f, KeyframeAnimations.degreeVec(3.278f, 0f, 3.348f), LINEAR),
            Keyframe(0.8f, KeyframeAnimations.degreeVec(3.728f, 3.245f, 3.52f), LINEAR),
            Keyframe(0.85f, KeyframeAnimations.degreeVec(3.9f, 6.172f, 3.348f), LINEAR),
            Keyframe(0.9f, KeyframeAnimations.degreeVec(3.728f, 8.495f, 2.848f), LINEAR),
            Keyframe(0.95f, KeyframeAnimations.degreeVec(3.278f, 9.986f, 2.069f), LINEAR),
            Keyframe(1f, KeyframeAnimations.degreeVec(2.722f, 10.5f, 1.088f), LINEAR),
        ))
        .addAnimation("neck", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(-1.27f, -2.5f, -0.204f), LINEAR),
            Keyframe(0.05f, KeyframeAnimations.degreeVec(-1.06f, -2.378f, 0f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(-0.98f, -2.023f, 0.204f), LINEAR),
            Keyframe(0.15f, KeyframeAnimations.degreeVec(-1.06f, -1.469f, 0.388f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.degreeVec(-1.27f, -0.773f, 0.534f), LINEAR),
            Keyframe(0.25f, KeyframeAnimations.degreeVec(-1.53f, 0f, 0.628f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(-1.74f, 0.773f, 0.66f), LINEAR),
            Keyframe(0.35f, KeyframeAnimations.degreeVec(-1.82f, 1.469f, 0.628f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(-1.74f, 2.023f, 0.534f), LINEAR),
            Keyframe(0.45f, KeyframeAnimations.degreeVec(-1.53f, 2.378f, 0.388f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.degreeVec(-1.27f, 2.5f, 0.204f), LINEAR),
            Keyframe(0.55f, KeyframeAnimations.degreeVec(-1.06f, 2.378f, 0f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(-0.98f, 2.023f, -0.204f), LINEAR),
            Keyframe(0.65f, KeyframeAnimations.degreeVec(-1.06f, 1.469f, -0.388f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.degreeVec(-1.27f, 0.773f, -0.534f), LINEAR),
            Keyframe(0.75f, KeyframeAnimations.degreeVec(-1.53f, 0f, -0.628f), LINEAR),
            Keyframe(0.8f, KeyframeAnimations.degreeVec(-1.74f, -0.773f, -0.66f), LINEAR),
            Keyframe(0.85f, KeyframeAnimations.degreeVec(-1.82f, -1.469f, -0.628f), LINEAR),
            Keyframe(0.9f, KeyframeAnimations.degreeVec(-1.74f, -2.023f, -0.534f), LINEAR),
            Keyframe(0.95f, KeyframeAnimations.degreeVec(-1.53f, -2.378f, -0.388f), LINEAR),
            Keyframe(1f, KeyframeAnimations.degreeVec(-1.27f, -2.5f, -0.204f), LINEAR),
        ))
        .addAnimation("head", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(-2.427f, -3f, -0.204f), LINEAR),
            Keyframe(0.05f, KeyframeAnimations.degreeVec(-1.575f, -2.853f, 0f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(-0.886f, -2.427f, 0.204f), LINEAR),
            Keyframe(0.15f, KeyframeAnimations.degreeVec(-0.622f, -1.763f, 0.388f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.degreeVec(-0.885f, -0.927f, 0.534f), LINEAR),
            Keyframe(0.25f, KeyframeAnimations.degreeVec(-1.573f, 0f, 0.628f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(-2.425f, 0.927f, 0.66f), LINEAR),
            Keyframe(0.35f, KeyframeAnimations.degreeVec(-3.114f, 1.763f, 0.628f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(-3.378f, 2.427f, 0.534f), LINEAR),
            Keyframe(0.45f, KeyframeAnimations.degreeVec(-3.115f, 2.853f, 0.388f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.degreeVec(-2.427f, 3f, 0.204f), LINEAR),
            Keyframe(0.55f, KeyframeAnimations.degreeVec(-1.575f, 2.853f, 0f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(-0.886f, 2.427f, -0.204f), LINEAR),
            Keyframe(0.65f, KeyframeAnimations.degreeVec(-0.622f, 1.763f, -0.388f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.degreeVec(-0.885f, 0.927f, -0.534f), LINEAR),
            Keyframe(0.75f, KeyframeAnimations.degreeVec(-1.573f, 0f, -0.628f), LINEAR),
            Keyframe(0.8f, KeyframeAnimations.degreeVec(-2.425f, -0.927f, -0.66f), LINEAR),
            Keyframe(0.85f, KeyframeAnimations.degreeVec(-3.114f, -1.763f, -0.628f), LINEAR),
            Keyframe(0.9f, KeyframeAnimations.degreeVec(-3.378f, -2.427f, -0.534f), LINEAR),
            Keyframe(0.95f, KeyframeAnimations.degreeVec(-3.115f, -2.853f, -0.388f), LINEAR),
            Keyframe(1f, KeyframeAnimations.degreeVec(-2.427f, -3f, -0.204f), LINEAR),
        ))
        .addAnimation("right_arm", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(16.263f, 0f, 3.473f), LINEAR),
            Keyframe(0.05f, KeyframeAnimations.degreeVec(16.45f, 0f, 3.488f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(14.792f, 0f, 3.357f), LINEAR),
            Keyframe(0.15f, KeyframeAnimations.degreeVec(11.45f, 0f, 3.093f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.degreeVec(6.753f, 0f, 2.723f), LINEAR),
            Keyframe(0.25f, KeyframeAnimations.degreeVec(1.16f, 0f, 2.281f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(-4.781f, 0f, 2.188f), LINEAR),
            Keyframe(0.35f, KeyframeAnimations.degreeVec(-10.49f, 0f, 2.639f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(-15.406f, 0f, 3.027f), LINEAR),
            Keyframe(0.45f, KeyframeAnimations.degreeVec(-19.05f, 0f, 3.314f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.degreeVec(-21.063f, 0f, 3.473f), LINEAR),
            Keyframe(0.55f, KeyframeAnimations.degreeVec(-21.25f, 0f, 3.488f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(-19.592f, 0f, 3.357f), LINEAR),
            Keyframe(0.65f, KeyframeAnimations.degreeVec(-16.25f, 0f, 3.093f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.degreeVec(-11.553f, 0f, 2.723f), LINEAR),
            Keyframe(0.75f, KeyframeAnimations.degreeVec(-5.96f, 0f, 2.281f), LINEAR),
            Keyframe(0.8f, KeyframeAnimations.degreeVec(-0.019f, 0f, 2.188f), LINEAR),
            Keyframe(0.85f, KeyframeAnimations.degreeVec(5.69f, 0f, 2.639f), LINEAR),
            Keyframe(0.9f, KeyframeAnimations.degreeVec(10.606f, 0f, 3.027f), LINEAR),
            Keyframe(0.95f, KeyframeAnimations.degreeVec(14.25f, 0f, 3.314f), LINEAR),
            Keyframe(1f, KeyframeAnimations.degreeVec(16.263f, 0f, 3.473f), LINEAR),
        ))
        .addAnimation("left_arm", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(-21.063f, 0f, -3.473f), LINEAR),
            Keyframe(0.05f, KeyframeAnimations.degreeVec(-21.25f, 0f, -3.488f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(-19.592f, 0f, -3.357f), LINEAR),
            Keyframe(0.15f, KeyframeAnimations.degreeVec(-16.25f, 0f, -3.093f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.degreeVec(-11.553f, 0f, -2.723f), LINEAR),
            Keyframe(0.25f, KeyframeAnimations.degreeVec(-5.96f, 0f, -2.281f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(-0.019f, 0f, -2.188f), LINEAR),
            Keyframe(0.35f, KeyframeAnimations.degreeVec(5.69f, 0f, -2.639f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(10.606f, 0f, -3.027f), LINEAR),
            Keyframe(0.45f, KeyframeAnimations.degreeVec(14.25f, 0f, -3.314f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.degreeVec(16.263f, 0f, -3.473f), LINEAR),
            Keyframe(0.55f, KeyframeAnimations.degreeVec(16.45f, 0f, -3.488f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(14.792f, 0f, -3.357f), LINEAR),
            Keyframe(0.65f, KeyframeAnimations.degreeVec(11.45f, 0f, -3.093f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.degreeVec(6.753f, 0f, -2.723f), LINEAR),
            Keyframe(0.75f, KeyframeAnimations.degreeVec(1.16f, 0f, -2.281f), LINEAR),
            Keyframe(0.8f, KeyframeAnimations.degreeVec(-4.781f, 0f, -2.188f), LINEAR),
            Keyframe(0.85f, KeyframeAnimations.degreeVec(-10.49f, 0f, -2.639f), LINEAR),
            Keyframe(0.9f, KeyframeAnimations.degreeVec(-15.406f, 0f, -3.027f), LINEAR),
            Keyframe(0.95f, KeyframeAnimations.degreeVec(-19.05f, 0f, -3.314f), LINEAR),
            Keyframe(1f, KeyframeAnimations.degreeVec(-21.063f, 0f, -3.473f), LINEAR),
        ))
        .build()

    val RUN: AnimationDefinition = AnimationDefinition.Builder.withLength(1f)
        .looping()
        .addAnimation("hips", position(
            Keyframe(0f, KeyframeAnimations.posVec(-0.213f, -1.589f, 0f), LINEAR),
            Keyframe(0.05f, KeyframeAnimations.posVec(-0.342f, -2.681f, 0f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.posVec(-0.438f, -3.818f, 0f), LINEAR),
            Keyframe(0.15f, KeyframeAnimations.posVec(-0.491f, -4.567f, 0f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.posVec(-0.496f, -4.64f, 0f), LINEAR),
            Keyframe(0.25f, KeyframeAnimations.posVec(-0.452f, -4.011f, 0f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.posVec(-0.364f, -2.919f, 0f), LINEAR),
            Keyframe(0.35f, KeyframeAnimations.posVec(-0.241f, -1.782f, 0f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.posVec(-0.094f, -1.033f, 0f), LINEAR),
            Keyframe(0.45f, KeyframeAnimations.posVec(0.063f, -0.96f, 0f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.posVec(0.213f, -1.589f, 0f), LINEAR),
            Keyframe(0.55f, KeyframeAnimations.posVec(0.342f, -2.681f, 0f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.posVec(0.438f, -3.818f, 0f), LINEAR),
            Keyframe(0.65f, KeyframeAnimations.posVec(0.491f, -4.567f, 0f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.posVec(0.496f, -4.64f, 0f), LINEAR),
            Keyframe(0.75f, KeyframeAnimations.posVec(0.452f, -4.011f, 0f), LINEAR),
            Keyframe(0.8f, KeyframeAnimations.posVec(0.364f, -2.919f, 0f), LINEAR),
            Keyframe(0.85f, KeyframeAnimations.posVec(0.241f, -1.782f, 0f), LINEAR),
            Keyframe(0.9f, KeyframeAnimations.posVec(0.094f, -1.033f, 0f), LINEAR),
            Keyframe(0.95f, KeyframeAnimations.posVec(-0.063f, -0.96f, 0f), LINEAR),
            Keyframe(1f, KeyframeAnimations.posVec(-0.213f, -1.589f, 0f), LINEAR),
        ))
        .addAnimation("right_thigh", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(-34.677f, 0f, -0.544f), LINEAR),
            Keyframe(0.05f, KeyframeAnimations.degreeVec(-43.921f, 0f, -0.92f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(-54.024f, 0f, -1.244f), LINEAR),
            Keyframe(0.15f, KeyframeAnimations.degreeVec(-55.63f, 0f, -1.448f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.degreeVec(-49.15f, 0f, -1.468f), LINEAR),
            Keyframe(0.25f, KeyframeAnimations.degreeVec(-36.426f, 0f, -1.297f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(-19.681f, 0f, -0.991f), LINEAR),
            Keyframe(0.35f, KeyframeAnimations.degreeVec(1.28f, 0f, -0.621f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(4.735f, 0f, -0.234f), LINEAR),
            Keyframe(0.45f, KeyframeAnimations.degreeVec(-1.579f, 0f, 0.156f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.degreeVec(-12.44f, 0f, 0.544f), LINEAR),
            Keyframe(0.55f, KeyframeAnimations.degreeVec(-28.008f, 0f, 0.92f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(-50.286f, 0f, 1.244f), LINEAR),
            Keyframe(0.65f, KeyframeAnimations.degreeVec(-78.576f, 0f, 1.448f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.degreeVec(-95.095f, 0f, 1.468f), LINEAR),
            Keyframe(0.75f, KeyframeAnimations.degreeVec(-92.655f, 0f, 1.297f), LINEAR),
            Keyframe(0.8f, KeyframeAnimations.degreeVec(-79.179f, 0f, 0.991f), LINEAR),
            Keyframe(0.85f, KeyframeAnimations.degreeVec(-64.283f, 0f, 0.621f), LINEAR),
            Keyframe(0.9f, KeyframeAnimations.degreeVec(-48.419f, 0f, 0.234f), LINEAR),
            Keyframe(0.95f, KeyframeAnimations.degreeVec(-35.092f, 0f, -0.156f), LINEAR),
            Keyframe(1f, KeyframeAnimations.degreeVec(-34.677f, 0f, -0.544f), LINEAR),
        ))
        .addAnimation("right_shin", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(14.841f, 0f, 0f), LINEAR),
            Keyframe(0.05f, KeyframeAnimations.degreeVec(41.45f, 0f, 0f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(68.301f, 0f, 0f), LINEAR),
            Keyframe(0.15f, KeyframeAnimations.degreeVec(83.359f, 0f, 0f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.degreeVec(87.697f, 0f, 0f), LINEAR),
            Keyframe(0.25f, KeyframeAnimations.degreeVec(81.997f, 0f, 0f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(67.217f, 0f, 0f), LINEAR),
            Keyframe(0.35f, KeyframeAnimations.degreeVec(42.218f, 0f, 0f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(48.967f, 0f, 0f), LINEAR),
            Keyframe(0.45f, KeyframeAnimations.degreeVec(67.857f, 0f, 0f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.degreeVec(88.751f, 0f, 0f), LINEAR),
            Keyframe(0.55f, KeyframeAnimations.degreeVec(109.774f, 0f, 0f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(128.42f, 0f, 0f), LINEAR),
            Keyframe(0.65f, KeyframeAnimations.degreeVec(138.606f, 0f, 0f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.degreeVec(131.992f, 0f, 0f), LINEAR),
            Keyframe(0.75f, KeyframeAnimations.degreeVec(112.208f, 0f, 0f), LINEAR),
            Keyframe(0.8f, KeyframeAnimations.degreeVec(84.237f, 0f, 0f), LINEAR),
            Keyframe(0.85f, KeyframeAnimations.degreeVec(55.798f, 0f, 0f), LINEAR),
            Keyframe(0.9f, KeyframeAnimations.degreeVec(27.694f, 0f, 0f), LINEAR),
            Keyframe(0.95f, KeyframeAnimations.degreeVec(7.503f, 0f, 0f), LINEAR),
            Keyframe(1f, KeyframeAnimations.degreeVec(14.841f, 0f, 0f), LINEAR),
        ))
        .addAnimation("left_thigh", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(-12.44f, 0f, -0.544f), LINEAR),
            Keyframe(0.05f, KeyframeAnimations.degreeVec(-28.008f, 0f, -0.92f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(-50.286f, 0f, -1.244f), LINEAR),
            Keyframe(0.15f, KeyframeAnimations.degreeVec(-78.576f, 0f, -1.448f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.degreeVec(-95.095f, 0f, -1.468f), LINEAR),
            Keyframe(0.25f, KeyframeAnimations.degreeVec(-92.655f, 0f, -1.297f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(-79.179f, 0f, -0.991f), LINEAR),
            Keyframe(0.35f, KeyframeAnimations.degreeVec(-64.283f, 0f, -0.621f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(-48.419f, 0f, -0.234f), LINEAR),
            Keyframe(0.45f, KeyframeAnimations.degreeVec(-35.092f, 0f, 0.156f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.degreeVec(-34.677f, 0f, 0.544f), LINEAR),
            Keyframe(0.55f, KeyframeAnimations.degreeVec(-43.921f, 0f, 0.92f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(-54.024f, 0f, 1.244f), LINEAR),
            Keyframe(0.65f, KeyframeAnimations.degreeVec(-55.63f, 0f, 1.448f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.degreeVec(-49.15f, 0f, 1.468f), LINEAR),
            Keyframe(0.75f, KeyframeAnimations.degreeVec(-36.426f, 0f, 1.297f), LINEAR),
            Keyframe(0.8f, KeyframeAnimations.degreeVec(-19.681f, 0f, 0.991f), LINEAR),
            Keyframe(0.85f, KeyframeAnimations.degreeVec(1.28f, 0f, 0.621f), LINEAR),
            Keyframe(0.9f, KeyframeAnimations.degreeVec(4.735f, 0f, 0.234f), LINEAR),
            Keyframe(0.95f, KeyframeAnimations.degreeVec(-1.579f, 0f, -0.156f), LINEAR),
            Keyframe(1f, KeyframeAnimations.degreeVec(-12.44f, 0f, -0.544f), LINEAR),
        ))
        .addAnimation("left_shin", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(88.751f, 0f, 0f), LINEAR),
            Keyframe(0.05f, KeyframeAnimations.degreeVec(109.774f, 0f, 0f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(128.42f, 0f, 0f), LINEAR),
            Keyframe(0.15f, KeyframeAnimations.degreeVec(138.606f, 0f, 0f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.degreeVec(131.992f, 0f, 0f), LINEAR),
            Keyframe(0.25f, KeyframeAnimations.degreeVec(112.208f, 0f, 0f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(84.237f, 0f, 0f), LINEAR),
            Keyframe(0.35f, KeyframeAnimations.degreeVec(55.798f, 0f, 0f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(27.694f, 0f, 0f), LINEAR),
            Keyframe(0.45f, KeyframeAnimations.degreeVec(7.503f, 0f, 0f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.degreeVec(14.841f, 0f, 0f), LINEAR),
            Keyframe(0.55f, KeyframeAnimations.degreeVec(41.45f, 0f, 0f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(68.301f, 0f, 0f), LINEAR),
            Keyframe(0.65f, KeyframeAnimations.degreeVec(83.359f, 0f, 0f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.degreeVec(87.697f, 0f, 0f), LINEAR),
            Keyframe(0.75f, KeyframeAnimations.degreeVec(81.997f, 0f, 0f), LINEAR),
            Keyframe(0.8f, KeyframeAnimations.degreeVec(67.217f, 0f, 0f), LINEAR),
            Keyframe(0.85f, KeyframeAnimations.degreeVec(42.218f, 0f, 0f), LINEAR),
            Keyframe(0.9f, KeyframeAnimations.degreeVec(48.967f, 0f, 0f), LINEAR),
            Keyframe(0.95f, KeyframeAnimations.degreeVec(67.857f, 0f, 0f), LINEAR),
            Keyframe(1f, KeyframeAnimations.degreeVec(88.751f, 0f, 0f), LINEAR),
        ))
        .addAnimation("pelvis", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(3.25f, -7f, 1.064f), LINEAR),
            Keyframe(0.05f, KeyframeAnimations.degreeVec(3.25f, -6.657f, 1.711f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(3.25f, -5.663f, 2.191f), LINEAR),
            Keyframe(0.15f, KeyframeAnimations.degreeVec(3.25f, -4.114f, 2.456f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.degreeVec(3.25f, -2.163f, 2.48f), LINEAR),
            Keyframe(0.25f, KeyframeAnimations.degreeVec(3.25f, 0f, 2.262f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(3.25f, 2.163f, 1.822f), LINEAR),
            Keyframe(0.35f, KeyframeAnimations.degreeVec(3.25f, 4.114f, 1.204f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(3.25f, 5.663f, 0.468f), LINEAR),
            Keyframe(0.45f, KeyframeAnimations.degreeVec(3.25f, 6.657f, -0.313f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.degreeVec(3.25f, 7f, -1.064f), LINEAR),
            Keyframe(0.55f, KeyframeAnimations.degreeVec(3.25f, 6.657f, -1.711f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(3.25f, 5.663f, -2.191f), LINEAR),
            Keyframe(0.65f, KeyframeAnimations.degreeVec(3.25f, 4.114f, -2.456f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.degreeVec(3.25f, 2.163f, -2.48f), LINEAR),
            Keyframe(0.75f, KeyframeAnimations.degreeVec(3.25f, 0f, -2.262f), LINEAR),
            Keyframe(0.8f, KeyframeAnimations.degreeVec(3.25f, -2.163f, -1.822f), LINEAR),
            Keyframe(0.85f, KeyframeAnimations.degreeVec(3.25f, -4.114f, -1.204f), LINEAR),
            Keyframe(0.9f, KeyframeAnimations.degreeVec(3.25f, -5.663f, -0.468f), LINEAR),
            Keyframe(0.95f, KeyframeAnimations.degreeVec(3.25f, -6.657f, 0.313f), LINEAR),
            Keyframe(1f, KeyframeAnimations.degreeVec(3.25f, -7f, 1.064f), LINEAR),
        ))
        .addAnimation("torso", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(9.24f, 14.7f, -1.703f), LINEAR),
            Keyframe(0.05f, KeyframeAnimations.degreeVec(8.415f, 13.981f, -2.738f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(8.1f, 11.893f, -3.505f), LINEAR),
            Keyframe(0.15f, KeyframeAnimations.degreeVec(8.415f, 8.64f, -3.929f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.degreeVec(9.24f, 4.543f, -3.968f), LINEAR),
            Keyframe(0.25f, KeyframeAnimations.degreeVec(10.26f, 0f, -3.619f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(11.085f, -4.543f, -2.916f), LINEAR),
            Keyframe(0.35f, KeyframeAnimations.degreeVec(11.4f, -8.64f, -1.927f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(11.085f, -11.893f, -0.75f), LINEAR),
            Keyframe(0.45f, KeyframeAnimations.degreeVec(10.26f, -13.981f, 0.501f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.degreeVec(9.24f, -14.7f, 1.703f), LINEAR),
            Keyframe(0.55f, KeyframeAnimations.degreeVec(8.415f, -13.981f, 2.738f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(8.1f, -11.893f, 3.505f), LINEAR),
            Keyframe(0.65f, KeyframeAnimations.degreeVec(8.415f, -8.64f, 3.929f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.degreeVec(9.24f, -4.543f, 3.968f), LINEAR),
            Keyframe(0.75f, KeyframeAnimations.degreeVec(10.26f, 0f, 3.619f), LINEAR),
            Keyframe(0.8f, KeyframeAnimations.degreeVec(11.085f, 4.543f, 2.916f), LINEAR),
            Keyframe(0.85f, KeyframeAnimations.degreeVec(11.4f, 8.64f, 1.927f), LINEAR),
            Keyframe(0.9f, KeyframeAnimations.degreeVec(11.085f, 11.893f, 0.75f), LINEAR),
            Keyframe(0.95f, KeyframeAnimations.degreeVec(10.26f, 13.981f, -0.501f), LINEAR),
            Keyframe(1f, KeyframeAnimations.degreeVec(9.24f, 14.7f, -1.703f), LINEAR),
        ))
        .addAnimation("neck", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(-4.312f, -3.5f, 0.319f), LINEAR),
            Keyframe(0.05f, KeyframeAnimations.degreeVec(-3.927f, -3.329f, 0.513f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(-3.78f, -2.832f, 0.657f), LINEAR),
            Keyframe(0.15f, KeyframeAnimations.degreeVec(-3.927f, -2.057f, 0.737f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.degreeVec(-4.312f, -1.082f, 0.744f), LINEAR),
            Keyframe(0.25f, KeyframeAnimations.degreeVec(-4.788f, 0f, 0.679f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(-5.173f, 1.082f, 0.547f), LINEAR),
            Keyframe(0.35f, KeyframeAnimations.degreeVec(-5.32f, 2.057f, 0.361f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(-5.173f, 2.832f, 0.141f), LINEAR),
            Keyframe(0.45f, KeyframeAnimations.degreeVec(-4.788f, 3.329f, -0.094f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.degreeVec(-4.312f, 3.5f, -0.319f), LINEAR),
            Keyframe(0.55f, KeyframeAnimations.degreeVec(-3.927f, 3.329f, -0.513f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(-3.78f, 2.832f, -0.657f), LINEAR),
            Keyframe(0.65f, KeyframeAnimations.degreeVec(-3.927f, 2.057f, -0.737f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.degreeVec(-4.312f, 1.082f, -0.744f), LINEAR),
            Keyframe(0.75f, KeyframeAnimations.degreeVec(-4.788f, 0f, -0.679f), LINEAR),
            Keyframe(0.8f, KeyframeAnimations.degreeVec(-5.173f, -1.082f, -0.547f), LINEAR),
            Keyframe(0.85f, KeyframeAnimations.degreeVec(-5.32f, -2.057f, -0.361f), LINEAR),
            Keyframe(0.9f, KeyframeAnimations.degreeVec(-5.173f, -2.832f, -0.141f), LINEAR),
            Keyframe(0.95f, KeyframeAnimations.degreeVec(-4.788f, -3.329f, 0.094f), LINEAR),
            Keyframe(1f, KeyframeAnimations.degreeVec(-4.312f, -3.5f, 0.319f), LINEAR),
        ))
        .addAnimation("head", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(-7.282f, -4.2f, 0.319f), LINEAR),
            Keyframe(0.05f, KeyframeAnimations.degreeVec(-5.721f, -3.994f, 0.513f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(-4.457f, -3.398f, 0.657f), LINEAR),
            Keyframe(0.15f, KeyframeAnimations.degreeVec(-3.974f, -2.469f, 0.737f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.degreeVec(-4.455f, -1.298f, 0.744f), LINEAR),
            Keyframe(0.25f, KeyframeAnimations.degreeVec(-5.718f, 0f, 0.679f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(-7.279f, 1.298f, 0.547f), LINEAR),
            Keyframe(0.35f, KeyframeAnimations.degreeVec(-8.543f, 2.469f, 0.361f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(-9.026f, 3.398f, 0.141f), LINEAR),
            Keyframe(0.45f, KeyframeAnimations.degreeVec(-8.545f, 3.994f, -0.094f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.degreeVec(-7.282f, 4.2f, -0.319f), LINEAR),
            Keyframe(0.55f, KeyframeAnimations.degreeVec(-5.721f, 3.994f, -0.513f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(-4.457f, 3.398f, -0.657f), LINEAR),
            Keyframe(0.65f, KeyframeAnimations.degreeVec(-3.974f, 2.469f, -0.737f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.degreeVec(-4.455f, 1.298f, -0.744f), LINEAR),
            Keyframe(0.75f, KeyframeAnimations.degreeVec(-5.718f, 0f, -0.679f), LINEAR),
            Keyframe(0.8f, KeyframeAnimations.degreeVec(-7.279f, -1.298f, -0.547f), LINEAR),
            Keyframe(0.85f, KeyframeAnimations.degreeVec(-8.543f, -2.469f, -0.361f), LINEAR),
            Keyframe(0.9f, KeyframeAnimations.degreeVec(-9.026f, -3.398f, -0.141f), LINEAR),
            Keyframe(0.95f, KeyframeAnimations.degreeVec(-8.545f, -3.994f, 0.094f), LINEAR),
            Keyframe(1f, KeyframeAnimations.degreeVec(-7.282f, -4.2f, 0.319f), LINEAR),
        ))
        .addAnimation("right_arm", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(17.598f, 0f, 3.473f), LINEAR),
            Keyframe(0.05f, KeyframeAnimations.degreeVec(17.932f, 0f, 3.488f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(14.964f, 0f, 3.357f), LINEAR),
            Keyframe(0.15f, KeyframeAnimations.degreeVec(8.985f, 0f, 3.093f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.degreeVec(0.58f, 0f, 2.723f), LINEAR),
            Keyframe(0.25f, KeyframeAnimations.degreeVec(-9.429f, 0f, 2.281f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(-20.061f, 0f, 2.188f), LINEAR),
            Keyframe(0.35f, KeyframeAnimations.degreeVec(-30.276f, 0f, 2.639f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(-39.075f, 0f, 3.027f), LINEAR),
            Keyframe(0.45f, KeyframeAnimations.degreeVec(-45.594f, 0f, 3.314f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.degreeVec(-49.198f, 0f, 3.473f), LINEAR),
            Keyframe(0.55f, KeyframeAnimations.degreeVec(-49.532f, 0f, 3.488f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(-46.564f, 0f, 3.357f), LINEAR),
            Keyframe(0.65f, KeyframeAnimations.degreeVec(-40.585f, 0f, 3.093f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.degreeVec(-32.18f, 0f, 2.723f), LINEAR),
            Keyframe(0.75f, KeyframeAnimations.degreeVec(-22.171f, 0f, 2.281f), LINEAR),
            Keyframe(0.8f, KeyframeAnimations.degreeVec(-11.539f, 0f, 2.188f), LINEAR),
            Keyframe(0.85f, KeyframeAnimations.degreeVec(-1.324f, 0f, 2.639f), LINEAR),
            Keyframe(0.9f, KeyframeAnimations.degreeVec(7.475f, 0f, 3.027f), LINEAR),
            Keyframe(0.95f, KeyframeAnimations.degreeVec(13.994f, 0f, 3.314f), LINEAR),
            Keyframe(1f, KeyframeAnimations.degreeVec(17.598f, 0f, 3.473f), LINEAR),
        ))
        .addAnimation("left_arm", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(-49.198f, 0f, -3.473f), LINEAR),
            Keyframe(0.05f, KeyframeAnimations.degreeVec(-49.532f, 0f, -3.488f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(-46.564f, 0f, -3.357f), LINEAR),
            Keyframe(0.15f, KeyframeAnimations.degreeVec(-40.585f, 0f, -3.093f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.degreeVec(-32.18f, 0f, -2.723f), LINEAR),
            Keyframe(0.25f, KeyframeAnimations.degreeVec(-22.171f, 0f, -2.281f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(-11.539f, 0f, -2.188f), LINEAR),
            Keyframe(0.35f, KeyframeAnimations.degreeVec(-1.324f, 0f, -2.639f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(7.475f, 0f, -3.027f), LINEAR),
            Keyframe(0.45f, KeyframeAnimations.degreeVec(13.994f, 0f, -3.314f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.degreeVec(17.598f, 0f, -3.473f), LINEAR),
            Keyframe(0.55f, KeyframeAnimations.degreeVec(17.932f, 0f, -3.488f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(14.964f, 0f, -3.357f), LINEAR),
            Keyframe(0.65f, KeyframeAnimations.degreeVec(8.985f, 0f, -3.093f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.degreeVec(0.58f, 0f, -2.723f), LINEAR),
            Keyframe(0.75f, KeyframeAnimations.degreeVec(-9.429f, 0f, -2.281f), LINEAR),
            Keyframe(0.8f, KeyframeAnimations.degreeVec(-20.061f, 0f, -2.188f), LINEAR),
            Keyframe(0.85f, KeyframeAnimations.degreeVec(-30.276f, 0f, -2.639f), LINEAR),
            Keyframe(0.9f, KeyframeAnimations.degreeVec(-39.075f, 0f, -3.027f), LINEAR),
            Keyframe(0.95f, KeyframeAnimations.degreeVec(-45.594f, 0f, -3.314f), LINEAR),
            Keyframe(1f, KeyframeAnimations.degreeVec(-49.198f, 0f, -3.473f), LINEAR),
        ))
        .build()

    val IDLE: AnimationDefinition = AnimationDefinition.Builder.withLength(4f)
        .looping()
        .addAnimation("torso", position(
            Keyframe(0f, KeyframeAnimations.posVec(0f, 0f, 0f), CATMULLROM),
            Keyframe(1f, KeyframeAnimations.posVec(0f, 0.225f, 0f), CATMULLROM),
            Keyframe(2f, KeyframeAnimations.posVec(0f, 0.45f, 0f), CATMULLROM),
            Keyframe(3f, KeyframeAnimations.posVec(0f, 0.225f, 0f), CATMULLROM),
            Keyframe(4f, KeyframeAnimations.posVec(0f, 0f, 0f), CATMULLROM),
        ))
        .addAnimation("torso", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(0f, 0f, 0f), CATMULLROM),
            Keyframe(1f, KeyframeAnimations.degreeVec(-0.6f, 0f, 0f), CATMULLROM),
            Keyframe(2f, KeyframeAnimations.degreeVec(-1.2f, 0f, 0f), CATMULLROM),
            Keyframe(3f, KeyframeAnimations.degreeVec(-0.6f, 0f, 0f), CATMULLROM),
            Keyframe(4f, KeyframeAnimations.degreeVec(0f, 0f, 0f), CATMULLROM),
        ))
        .addAnimation("head", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(0f, 0f, 0f), CATMULLROM),
            Keyframe(1f, KeyframeAnimations.degreeVec(0.75f, 0f, 0f), CATMULLROM),
            Keyframe(2f, KeyframeAnimations.degreeVec(1.5f, 0f, 0f), CATMULLROM),
            Keyframe(3f, KeyframeAnimations.degreeVec(0.75f, 0f, 0f), CATMULLROM),
            Keyframe(4f, KeyframeAnimations.degreeVec(0f, 0f, 0f), CATMULLROM),
        ))
        .addAnimation("right_arm", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(0f, 0f, 1f), CATMULLROM),
            Keyframe(1f, KeyframeAnimations.degreeVec(0.75f, 0f, 1.8f), CATMULLROM),
            Keyframe(2f, KeyframeAnimations.degreeVec(1.5f, 0f, 2.6f), CATMULLROM),
            Keyframe(3f, KeyframeAnimations.degreeVec(0.75f, 0f, 1.8f), CATMULLROM),
            Keyframe(4f, KeyframeAnimations.degreeVec(0f, 0f, 1f), CATMULLROM),
        ))
        .addAnimation("left_arm", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(0f, 0f, -1f), CATMULLROM),
            Keyframe(1f, KeyframeAnimations.degreeVec(0.75f, 0f, -1.8f), CATMULLROM),
            Keyframe(2f, KeyframeAnimations.degreeVec(1.5f, 0f, -2.6f), CATMULLROM),
            Keyframe(3f, KeyframeAnimations.degreeVec(0.75f, 0f, -1.8f), CATMULLROM),
            Keyframe(4f, KeyframeAnimations.degreeVec(0f, 0f, -1f), CATMULLROM),
        ))
        .build()

    val REST: AnimationDefinition = AnimationDefinition.Builder.withLength(0.7f)
        .addAnimation("hips", position(
            Keyframe(0f, KeyframeAnimations.posVec(0f, 0f, 0f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.posVec(0f, -0.415f, 0.138f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.posVec(0f, -1.487f, 0.496f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.posVec(0f, -2.952f, 0.984f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.posVec(0f, -4.548f, 1.516f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.posVec(0f, -6.013f, 2.004f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.posVec(0f, -7.085f, 2.362f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.posVec(0f, -7.5f, 2.5f), LINEAR),
        ))
        .addAnimation("right_thigh", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(-21.831f, 0f, 0f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.degreeVec(-33.25f, 0f, 0f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(-44.582f, 0f, 0f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(-55.116f, 0f, 0f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.degreeVec(-64.147f, 0f, 0f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(-70.625f, 0f, 0f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.degreeVec(-73.134f, 0f, 0f), LINEAR),
        ))
        .addAnimation("right_shin", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(36.647f, 0f, 0f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.degreeVec(54.119f, 0f, 0f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(70.118f, 0f, 0f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(83.647f, 0f, 0f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.degreeVec(94.122f, 0f, 0f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(100.966f, 0f, 0f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.degreeVec(103.465f, 0f, 0f), LINEAR),
        ))
        .addAnimation("left_thigh", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(-21.831f, 0f, 0f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.degreeVec(-33.25f, 0f, 0f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(-44.582f, 0f, 0f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(-55.116f, 0f, 0f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.degreeVec(-64.147f, 0f, 0f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(-70.625f, 0f, 0f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.degreeVec(-73.134f, 0f, 0f), LINEAR),
        ))
        .addAnimation("left_shin", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(36.647f, 0f, 0f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.degreeVec(54.119f, 0f, 0f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(70.118f, 0f, 0f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(83.647f, 0f, 0f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.degreeVec(94.122f, 0f, 0f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(100.966f, 0f, 0f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.degreeVec(103.465f, 0f, 0f), LINEAR),
        ))
        .addAnimation("torso", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.degreeVec(0.086f, 0f, 0f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(1.86f, 0f, 0f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(5.117f, 0f, 0f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.degreeVec(8.778f, 0f, 0f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(11.765f, 0f, 0f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.degreeVec(13f, 0f, 0f), LINEAR),
        ))
        .addAnimation("head", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.degreeVec(0.178f, 0f, 0f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(3.863f, 0f, 0f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(10.627f, 0f, 0f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.degreeVec(18.23f, 0f, 0f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(24.434f, 0f, 0f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.degreeVec(27f, 0f, 0f), LINEAR),
        ))
        .addAnimation("right_arm", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.degreeVec(-0.112f, 0f, 0.013f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(-2.432f, 0f, 0.286f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(-6.691f, 0f, 0.787f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.degreeVec(-11.478f, 0f, 1.35f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(-15.385f, 0f, 1.81f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.degreeVec(-17f, 0f, 2f), LINEAR),
        ))
        .addAnimation("left_arm", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
            Keyframe(0.2f, KeyframeAnimations.degreeVec(-0.112f, 0f, -0.013f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(-2.432f, 0f, -0.286f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(-6.691f, 0f, -0.787f), LINEAR),
            Keyframe(0.5f, KeyframeAnimations.degreeVec(-11.478f, 0f, -1.35f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(-15.385f, 0f, -1.81f), LINEAR),
            Keyframe(0.7f, KeyframeAnimations.degreeVec(-17f, 0f, -2f), LINEAR),
        ))
        .build()

    val STRIKE_HELD: AnimationDefinition = AnimationDefinition.Builder.withLength(0.6f)
        .addAnimation("left_arm", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(-150f, 0f, 0f), LINEAR),
            Keyframe(0.22f, KeyframeAnimations.degreeVec(-48f, 0f, 0f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(-38f, 0f, 0f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
        ))
        .addAnimation("torso", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(-7f, -14f, 0f), LINEAR),
            Keyframe(0.22f, KeyframeAnimations.degreeVec(15f, 14f, 0f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(13f, 11.2f, 0f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
        ))
        .addAnimation("head", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(4.2f, 11.2f, 0f), LINEAR),
            Keyframe(0.22f, KeyframeAnimations.degreeVec(-9f, -11.2f, 0f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(-7.8f, -8.96f, 0f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
        ))
        .build()

    val STRIKE_BARE: AnimationDefinition = AnimationDefinition.Builder.withLength(0.6f)
        .addAnimation("left_arm", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(-150f, 0f, 0f), LINEAR),
            Keyframe(0.22f, KeyframeAnimations.degreeVec(-48f, 0f, 0f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(-38f, 0f, 0f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
        ))
        .addAnimation("right_arm", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(-150f, 0f, 0f), LINEAR),
            Keyframe(0.22f, KeyframeAnimations.degreeVec(-48f, 0f, 0f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(-38f, 0f, 0f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
        ))
        .addAnimation("torso", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(-7f, 0f, 0f), LINEAR),
            Keyframe(0.22f, KeyframeAnimations.degreeVec(15f, 0f, 0f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(13f, 0f, 0f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
        ))
        .addAnimation("head", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
            Keyframe(0.1f, KeyframeAnimations.degreeVec(4.2f, 0f, 0f), LINEAR),
            Keyframe(0.22f, KeyframeAnimations.degreeVec(-9f, 0f, 0f), LINEAR),
            Keyframe(0.3f, KeyframeAnimations.degreeVec(-7.8f, 0f, 0f), LINEAR),
            Keyframe(0.6f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
        ))
        .build()

    val FIRE: AnimationDefinition = AnimationDefinition.Builder.withLength(0.4f)
        .addAnimation("head", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
            Keyframe(0.05f, KeyframeAnimations.degreeVec(-5f, 0f, 0f), LINEAR),
            Keyframe(0.15f, KeyframeAnimations.degreeVec(-3f, 0f, 0f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
        ))
        .addAnimation("head", position(
            Keyframe(0f, KeyframeAnimations.posVec(0f, 0f, 0f), LINEAR),
            Keyframe(0.05f, KeyframeAnimations.posVec(0f, 0f, 0.9f), LINEAR),
            Keyframe(0.15f, KeyframeAnimations.posVec(0f, 0f, 0.54f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.posVec(0f, 0f, 0f), LINEAR),
        ))
        .addAnimation("torso", rotation(
            Keyframe(0f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
            Keyframe(0.05f, KeyframeAnimations.degreeVec(-2.5f, 0f, 0f), LINEAR),
            Keyframe(0.15f, KeyframeAnimations.degreeVec(-1.5f, 0f, 0f), LINEAR),
            Keyframe(0.4f, KeyframeAnimations.degreeVec(0f, 0f, 0f), LINEAR),
        ))
        .build()

    private fun rotation(vararg frames: Keyframe) = AnimationChannel(AnimationChannel.Targets.ROTATION, *frames)

    private fun position(vararg frames: Keyframe) = AnimationChannel(AnimationChannel.Targets.POSITION, *frames)

    private fun turnedPose(x: Float, y: Float, z: Float, xDegrees: Float, yDegrees: Float, zDegrees: Float): PartPose {
        fun radians(degrees: Float) = Math.toRadians(degrees.toDouble()).toFloat()
        return PartPose.offsetAndRotation(x, y, z, radians(xDegrees), radians(yDegrees), radians(zDegrees))
    }
}
