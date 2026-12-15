package co.voik.agesandtheart.client

import co.voik.agesandtheart.compat.ONLY_VERTEX_BINDING
import co.voik.agesandtheart.location
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology
import com.mojang.renderpearl.api.pipeline.BindGroupLayout
import com.mojang.renderpearl.api.pipeline.BlendFunction
import com.mojang.renderpearl.api.pipeline.ColorTargetState
import com.mojang.renderpearl.api.pipeline.DepthStencilState
import com.mojang.renderpearl.api.pipeline.RenderPipeline
import com.mojang.renderpearl.api.pipeline.CompareOp
import com.mojang.renderpearl.api.pipeline.UniformType
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.renderpearl.api.vertex.VertexFormat
import co.voik.ephemeris.client.DrawnOverWater
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.client.renderer.blockentity.AbstractEndPortalRenderer
import net.minecraft.client.renderer.oit.OitPipelineSet
import net.minecraft.client.renderer.rendertype.RenderSetup
import net.minecraft.client.renderer.rendertype.RenderType
import java.util.Optional

/**
 * Ways of drawing that vanilla has no arrangement for.
 *
 * Everything here is assembled out of vanilla's own shaders and blend modes — the mod ships no GLSL, and
 * nothing here waits on the asset pass.
 */
object AgeRenderTypes {

    /**
     * The two uniform buffers `core/position_color` reads, and **nothing else** — no `Fog`, which is the
     * whole point.
     *
     * Restated rather than borrowed: vanilla's own `MATRICES_PROJECTION_SNIPPET` says exactly this, and is
     * private. Two lines here beat widening vanilla's access in the two files that would have to be kept in
     * step for them.
     */
    internal val MATRICES_AND_PROJECTION: RenderPipeline.Snippet = RenderPipeline.builder()
        .withBindGroupLayout(
            BindGroupLayout.builder()
                .withUniform("DynamicTransforms", UniformType.UNIFORM_BUFFER)
                .withUniform("Projection", UniformType.UNIFORM_BUFFER)
                .build(),
        )
        .buildSnippet()

    /**
     * Light that the fog does not reach.
     *
     * **Fog is a property of the shader, not of where you draw.** One fog buffer is bound for the whole
     * level pass, and each fragment shader decides what to do with it — `core/rendertype_lightning`, which
     * `RenderTypes.dragonRays` uses, multiplies by `(1 - fogValue)`, so an additive glow fades to nothing
     * exactly where the fog ends. That is right for a meteor and wrong for a lure: in an abyss the whole
     * point of a light is that it is the thing you can see when nothing else is.
     *
     * `core/position_color` imports no fog at all — vanilla's own debug pipelines are built on it, which is
     * why this needs no shader of ours. What is ours is pairing it with the lightning blend, so the result
     * is `DRAGON_RAYS` exactly but for the fog: additive, depth-**tested** so rock still hides it, and no
     * depth write, which is the fault `AddedLight` records — a glow that stamps depth makes the water drawn
     * after it vanish in the patch behind.
     *
     * **Registering it is optional and deliberately skipped.** `GlDevice` compiles a pipeline lazily on
     * first use, so registration buys only the absence of a first-use hitch and would cost a loader-divergent
     * seam (NeoForge's `RegisterRenderPipelinesEvent`, Fabric's `FabricRenderPipeline`) for a pair of shader
     * compiles. Worth revisiting only if the first hadalfish anybody meets arrives with a stutter.
     *
     * **Nothing about it limits how far it carries**, which is the trap it comes with: an unfogged light is
     * visible as far as its entity is tracked. Whatever draws on this owes the world its own falloff —
     * see `HadalfishRenderer.SEEN_UNTIL`.
     */
    /**
     * The starfield drawn over everything, whatever the depth buffer says.
     *
     * Vanilla's `RenderTypes.endPortal` cannot do this: it carries `DepthStencilState.DEFAULT`, so terrain
     * between the eye and the field wins, and under an Age's world there is always terrain in the way. The
     * shaders, the samplers and the fifteen layers are vanilla's — only the depth test differs, and it is
     * `ALWAYS_PASS` with no write so the veil settles nothing and hides everything.
     *
     * **Culled, and the geometry is wound inward for it.** The veil is a closed box round the eye, so with
     * backface culling on each direction meets exactly one face and there is no draw-order fight between
     * the lid and the walls.
     *
     * Vanilla's three uniform snippets are restated because they are private, exactly as
     * [MATRICES_AND_PROJECTION] restates one of them.
     */
    val starFissureVeil: RenderType = RenderType.create(
        "age_star_fissure_veil",
        RenderSetup.builder(
            RenderPipeline.builder(takenApart(RenderPipelines.END_PORTAL))
                .withLocation("pipeline/star_fissure_veil".location())
                .withDepthStencilState(DepthStencilState(CompareOp.ALWAYS_PASS, true))
                .build(),
        )
            .withTexture("Sampler0", AbstractEndPortalRenderer.END_SKY_LOCATION)
            .withTexture("Sampler1", AbstractEndPortalRenderer.END_PORTAL_LOCATION)
            .createRenderSetup(),
    )

    /**
     * A vanilla pipeline taken apart, so one property of it can be put back differently.
     *
     * **Read off the built pipeline rather than restated**, which is what keeps it vanilla's: the shaders,
     * the bind group layouts, the vertex bindings and the end portal's fifteen layers all come from whatever
     * [pipeline] is on the day, so none of it can quietly fall out of step with a version that adds a uniform. `RenderPipeline` publishes a getter for nearly every field and `Snippet` is a
     * public record over the same ones, so this needs no widened access at all.
     *
     * The one exception is how many colour targets are live: a built pipeline does not say, so it is
     * counted off the array. Only the depth test is left [Optional.empty], for the builder to fill in.
     */
    // NeoForge's own deprecation, steering to a constructor that takes a field only it has. `common`
    // compiles against vanilla and cannot name it, and vanilla's is the shape this copies from.
    @Suppress("DEPRECATION")
    private fun takenApart(pipeline: RenderPipeline): RenderPipeline.Snippet {
        val colourTargets = pipeline.colorTargetStates.toTypedArray()
        return RenderPipeline.Snippet(
            pipeline.shaders,
            Optional.of(pipeline.shaderDefines),
            Optional.of(pipeline.bindGroupLayouts),
            colourTargets,
            colourTargets.count { it != null },
            Optional.empty(),
            Optional.of(pipeline.polygonMode),
            Optional.of(pipeline.isCull),
            pipeline.vertexFormatBindings.toTypedArray(),
            Optional.of(pipeline.primitiveTopology),
            pipeline.pushConstantSize(),
        )
    }

    /**
     * Light added to whatever is behind it, fading into the fog: `RenderTypes.dragonRays` exactly, bar the depth
     * write. 26.3 gave the dragon's rays `DepthStencilState.DEFAULT`, which writes depth, and a glow that stamps
     * depth makes whatever translucent is drawn after it — water above all — vanish in the patch behind it. Under
     * sorted transparency it is vanilla's own set for the rays, which accumulates rather than covers.
     */
    private val ADDED_LIGHT: RenderPipeline = RenderPipeline.builder(takenApart(RenderPipelines.DRAGON_RAYS))
        .withLocation("pipeline/added_light".location())
        .withDepthStencilState(DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
        .build()

    /**
     * Under sorted transparency, the first stage measures how near and far the translucent layers over each pixel lie,
     * and any fragment there with an alpha over 0.99 counts as opaque: vanilla then writes its depth into the main
     * depth buffer, and every translucent thing behind it (water, clouds, the light's own far side) is culled. An
     * additive glow covers nothing, but a bright one near the eye is that opaque, so its fragments are kept out of
     * that stage entirely. The later stages place it within whatever bounds the rest set.
     */
    private val MEASURES_NOTHING = DepthStencilState(CompareOp.NEVER_PASS, false)

    private val SORTED_ADDED_LIGHT: OitPipelineSet = RenderPipelines.OIT_DRAGON_RAYS.let { rays ->
        val depthBounds = RenderPipeline.builder(takenApart(rays.depthBoundsPipeline))
            .withLocation("pipeline/oit_depth_bounds_added_light".location())
            .withDepthStencilState(MEASURES_NOTHING)
            .build()
        OitPipelineSet(depthBounds, rays.transmittancePipeline, rays.accumulatePipeline)
    }

    private fun addedLightNamed(name: String): RenderType = RenderType.create(
        name,
        RenderSetup.builder(ADDED_LIGHT).setOitPipelines(SORTED_ADDED_LIGHT).createRenderSetup(),
    )

    val addedLight: RenderType = addedLightNamed("age_added_light")

    /** [addedLight] drawn after the level's water ([DrawnOverWater]): a light cone in front of water stays lit. */
    val addedLightOverWater: RenderType = DrawnOverWater.add(addedLightNamed("age_added_light_over_water"))

    /** The glow bar how it blends and how it tests depth — see `SandColumnRenderer.SHARED` for why. */
    private val GLOW: RenderPipeline.Snippet = RenderPipeline.builder(MATRICES_AND_PROJECTION)
        .withVertexShader("core/position_color")
        .withFragmentShader("core/position_color")
        .withVertexBinding(ONLY_VERTEX_BINDING, DefaultVertexFormat.POSITION_COLOR)
        .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
        .buildSnippet()

    /**
     * A blended render type handed to `submitCustomGeometry` is drawn in the translucent phase, and on a
     * client that sorts its transparency that phase *is* the OIT one — which asks a render type for a
     * pipeline per `OitStage` and throws where there is none.
     *
     * `OIT_ADDITIVE` is the define vanilla's own `OIT_LIGHTNING` carries, and for the same reason: an
     * additive thing contributes light rather than covering what is behind it, so it is accumulated instead
     * of weighed against the layers under it. `core/position_color` already answers every OIT define. It is kept
     * out of the depth bounds for the reason [MEASURES_NOTHING] gives.
     */
    // NeoForge deprecates this for an extension of its own, which common cannot call.
    @Suppress("DEPRECATION")
    private val SORTED_GLOW: OitPipelineSet =
        OitPipelineSet.builder("age_light_through_fog", RenderPipeline.builder(GLOW).withShaderDefine("OIT_ADDITIVE"))
            .withDepthBoundsModifier { it.withDepthStencilState(MEASURES_NOTHING) }
            .build()

    private val LIGHT_THROUGH_FOG: RenderPipeline = RenderPipeline.builder(GLOW)
        .withLocation("pipeline/light_through_fog".location())
        .withColorTargetState(ColorTargetState(BlendFunction.LIGHTNING))
        // **Nearer is GREATER on 26.3, which reversed the depth buffer.** Every comparison vanilla
        // makes is `GREATER_THAN_OR_EQUAL` and not one is `LESS_THAN_OR_EQUAL`, so the old reading
        // passed exactly where it should have failed: a glow behind a wall is further away, which
        // is now the *smaller* depth, so the wall stopped hiding it. This is `DEFAULT` bar the
        // write, which a glow must not do or it would settle the water drawn after it.
        .withDepthStencilState(DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
        .build()

    private fun lightThroughFogNamed(name: String): RenderType = RenderType.create(
        name,
        RenderSetup.builder(LIGHT_THROUGH_FOG).setOitPipelines(SORTED_GLOW).createRenderSetup(),
    )

    val lightThroughFog: RenderType = lightThroughFogNamed("age_light_through_fog")

    /** Passes every depth test, so a wall in front of it hides nothing. */
    private val SEEN_THROUGH_WALLS = DepthStencilState(CompareOp.ALWAYS_PASS, false)

    // NeoForge deprecates this for an extension of its own, which common cannot call.
    @Suppress("DEPRECATION")
    private val SORTED_GLOW_THROUGH_WALLS: OitPipelineSet = OitPipelineSet.builder(
        "age_light_through_walls",
        RenderPipeline.builder(GLOW).withShaderDefine("OIT_ADDITIVE").withDepthStencilState(SEEN_THROUGH_WALLS),
    )
        .withDepthBoundsModifier { it.withDepthStencilState(MEASURES_NOTHING) }
        .build()

    private val LIGHT_THROUGH_WALLS: RenderPipeline = RenderPipeline.builder(GLOW)
        .withLocation("pipeline/light_through_walls".location())
        .withColorTargetState(ColorTargetState(BlendFunction.LIGHTNING))
        .withDepthStencilState(SEEN_THROUGH_WALLS)
        .build()

    /** [lightThroughFog] seen through whatever is in front of it: a marker for a place out of sight. */
    val lightThroughWalls: RenderType = RenderType.create(
        "age_light_through_walls",
        RenderSetup.builder(LIGHT_THROUGH_WALLS).setOitPipelines(SORTED_GLOW_THROUGH_WALLS).createRenderSetup(),
    )

    /** [lightThroughFog] drawn after the level's water ([DrawnOverWater]): a beam in front of water stays lit. */
    val lightThroughFogOverWater: RenderType = DrawnOverWater.add(lightThroughFogNamed("age_light_through_fog_over_water"))

}
