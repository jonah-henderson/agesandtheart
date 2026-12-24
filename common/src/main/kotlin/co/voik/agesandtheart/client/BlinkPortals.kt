package co.voik.agesandtheart.client

import co.voik.agesandtheart.compat.ONLY_VERTEX_BINDING
import co.voik.agesandtheart.content.BlinkPortalOpened
import co.voik.agesandtheart.content.PhasmiumBlink
import co.voik.agesandtheart.location
import co.voik.ephemeris.client.DrawnOverWater
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import com.mojang.renderpearl.api.pipeline.BindGroupLayout
import com.mojang.renderpearl.api.pipeline.BlendFunction
import com.mojang.renderpearl.api.pipeline.ColorTargetState
import com.mojang.renderpearl.api.pipeline.CompareOp
import com.mojang.renderpearl.api.pipeline.DepthStencilState
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology
import com.mojang.renderpearl.api.pipeline.RenderPipeline
import com.mojang.renderpearl.api.pipeline.UniformType
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.player.LocalPlayer
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.oit.OitPipelineSet
import net.minecraft.client.renderer.rendertype.RenderSetup
import net.minecraft.client.renderer.rendertype.RenderType
import net.minecraft.util.Mth
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The portals of phasmium boots ([PhasmiumBlink]): a rough oval swirling in phasmium's blue, all of it
 * `blink_portal.fsh`.
 *
 * While a blink is aimed its ghost stands where the portal would open, for the one aiming and seen through walls,
 * shedding motes of light that sink to the ground under it and glow where they land, so a place high in the air looks
 * it. Past a wall, whatever of it lies behind something is one flat colour, so the two look nothing alike (Jonah). Once
 * let go the portal itself opens on whoever blinked, for everyone to see, and a moment after it another where the ghost
 * was. They go in at one and come out at the other as that second begins, and both grow whole and close about them
 * ([Opened]).
 *
 * All are one quad of one shader, and the ghost stays until the portal out opens over it, so it becomes that portal.
 */
object BlinkPortals {

    /** Where a portal stands: over [feet], its face square to [yaw]. */
    private data class Place(val feet: Vec3, val yaw: Float)

    /** A portal open in [level]: one gone [into] by a player, or come out of. */
    private class Opened(val level: ClientLevel, place: Place, val into: Into?) {

        /** How many ticks ago it began to open, less than none for one still to. */
        var age = if (into == null) -PhasmiumBlink.EXIT_FOLLOWS_BY_TICKS else 0
        var place = place
            private set
        private var placeBefore = place

        val isShut: Boolean get() = age >= CLOSES_FROM_TICK + CLOSES_FOR_TICKS

        /** Kept on whoever is going in, running or falling, until they have gone. */
        fun tick() {
            age++
            placeBefore = place
            val feet = into?.let { level.getEntity(it.player) }?.position() ?: return
            val hasGone = age >= PhasmiumBlink.EXIT_FOLLOWS_BY_TICKS ||
                feet.distanceToSqr(into.comesOutAt) < feet.distanceToSqr(place.feet)
            if (!hasGone) place = Place(feet, place.yaw)
        }

        fun placeAt(partialTick: Float): Place =
            Place(placeBefore.feet.lerp(place.feet, partialTick.toDouble()), place.yaw)

        fun sizeAt(partialTick: Float): Float {
            val since = age + partialTick
            val opening = since / PhasmiumBlink.OPENS_FOR_TICKS
            val closing = 1.0f - (since - CLOSES_FROM_TICK) / CLOSES_FOR_TICKS
            return Mth.smoothstep(minOf(opening, closing).coerceIn(0.0f, 1.0f))
        }
    }

    /** Who is going into a portal, by entity id, and where they are to come out. */
    private data class Into(val player: Int, val comesOutAt: Vec3)

    private val open = mutableListOf<Opened>()

    private var ghost: Place? = null
    private var ghostBefore: Place? = null
    private var ground = 0.0

    /** Whether [ground] is any, rather than only as far down as is looked. */
    private var isOverGround = false
    private var throughWalls = false
    private var ghostStaysFor = 0
    private val ghostSize = EasedOverTicks(GHOST_OPENS_OVER, GHOST_CLOSES_OVER)

    /** How many times over the motes have fallen, kept so that a drop that changes does not throw them about. */
    private var falls = 0.0
    private var fallsBefore = 0.0

    /** The wearer let go over the ghost, which stands where it is until the portal out opens there. */
    fun blinked() {
        ghostStaysFor = PhasmiumBlink.EXIT_FOLLOWS_BY_TICKS
    }

    /** The server's word that a blink's portals have begun to open. */
    fun opened(payload: BlinkPortalOpened) {
        val level = Minecraft.getInstance().level ?: return
        val goesInAt = Place(payload.from, payload.yaw)
        open += Opened(level, goesInAt, Into(payload.player, comesOutAt = payload.feet))
        open += Opened(level, Place(payload.feet, payload.yaw), into = null)
        BlinkMotes.drawnIn(level, middleOf(goesInAt, inFront = true))
    }

    /** The end of a client tick, with where the blink being aimed would come out, if one is and it would anywhere. */
    fun tick(minecraft: Minecraft, landing: PhasmiumBlink.Landing?) {
        if (minecraft.isPaused) return
        minecraft.player?.let { moveTheGhost(it, landing) }
        for (portal in open) {
            portal.tick()
            val isLettingThemOut = portal.into == null && portal.age == 0
            if (isLettingThemOut) {
                BlinkMotes.thrownOut(portal.level, middleOf(portal.place), forwardOf(portal.place))
            }
        }
        open.removeIf { it.isShut || it.level !== minecraft.level }
    }

    private fun moveTheGhost(player: LocalPlayer, landing: PhasmiumBlink.Landing?) {
        fallsBefore = falls
        falls += 1.0 / roundTime()
        if (landing == null) {
            ghostSize.tick(rising = ghostStaysFor > 0)
            ghostStaysFor = maxOf(ghostStaysFor - 1, 0)
            ghostBefore = ghost
            if (ghostSize.isNothing) ghost = null
            return
        }
        ghostStaysFor = 0
        ghostSize.tick(rising = true)
        val next = Place(landing.feet, player.yRot)
        // It glides after the look, and jumps where the look crosses from one thing to another far behind it.
        ghostBefore = ghost?.takeIf { it.feet.distanceToSqr(next.feet) < GLIDES_WITHIN * GLIDES_WITHIN } ?: next
        ghost = next
        throughWalls = landing.throughWalls
        findTheGround(player, landing.feet)
    }

    /** Settles [ground] as the first ground or water under [feet], or as far down as is looked where there is none. */
    private fun findTheGround(player: LocalPlayer, feet: Vec3) {
        val from = feet.add(0.0, LOOKS_DOWN_FROM, 0.0)
        val to = feet.subtract(0.0, LOOKS_DOWN, 0.0)
        val hit = player.level().clip(ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, player))
        isOverGround = hit.type != HitResult.Type.MISS
        ground = if (isOverGround) hit.location.y else to.y
    }

    /** Leaving a world. */
    fun forget() {
        open.clear()
        ghost = null
        ghostBefore = null
        ghostStaysFor = 0
        ghostSize.forget()
    }

    /**
     * Every portal in sight, and the ghost of one being aimed; from `LevelRendererMixin`, the pose at the camera. Only in
     * the player's own level, which is where they all are.
     */
    fun submit(poseStack: PoseStack, collector: SubmitNodeCollector, camera: Vec3) {
        val minecraft = Minecraft.getInstance()
        if (!LevelBeingDrawn.isThePlayersOwn()) return
        val partialTick = minecraft.deltaTracker.getGameTimeDeltaPartialTick(false)
        val openHere = open.filter { it.level === minecraft.level && !isInTheFaceOf(minecraft, it, camera) }
        if (openHere.isNotEmpty()) {
            collector.submitCustomGeometry(poseStack, OPEN_PORTAL) { pose, buffer ->
                for (portal in openHere) {
                    val size = portal.sizeAt(partialTick)
                    val middle = middleOf(portal.placeAt(partialTick), inFront = portal.into != null)
                    oval(Drawn(pose, buffer, camera), middle, portal.place, size, solid = 1.0f, strength = 1.0f)
                }
            }
        }
        val to = ghost ?: return
        val from = ghostBefore ?: to
        val size = ghostSize.at(partialTick)
        if (size <= 0.0f) return
        val shown = Place(
            from.feet.lerp(to.feet, partialTick.toDouble()),
            Mth.rotLerp(partialTick, from.yaw, to.yaw),
        )
        // Fainter close to, where it would stand across the whole view.
        val near = ((camera.distanceTo(middleOf(shown)) - GONE_WITHIN) / (WHOLE_FROM - GONE_WITHIN)).coerceIn(0.0, 1.0)
        val strength = GHOST_STRENGTH * near.toFloat()
        val fallen = Mth.lerp(partialTick.toDouble(), fallsBefore, falls)
        // Short of a wall, all that ever lies behind anything is its rough edge, dipped into a floor or a wall beside.
        val drawnAs = if (WaterSurface.isBetween(camera, middleOf(shown))) GHOST_THROUGH_WATER else GHOST_OVER_WATER
        val inView = drawnAs.inView to false
        val passes = if (throughWalls) listOf(drawnAs.behind to true, inView) else listOf(inView)
        for ((type, isBehind) in passes) {
            collector.submitCustomGeometry(poseStack, type) { pose, buffer ->
                val drawn = Drawn(pose, buffer, camera, isBehind)
                oval(drawn, middleOf(shown), shown, size, solid = 0.0f, strength)
                motes(drawn, shown, fallen, strength * size)
            }
        }
    }

    /**
     * Whether [portal] is the one the wearer at this client is going into, seen from within them: it would stand
     * across their whole view as they go. They see it behind them once they have gone.
     */
    private fun isInTheFaceOf(minecraft: Minecraft, portal: Opened, camera: Vec3): Boolean {
        val isTheirs = portal.into != null && portal.into.player == minecraft.player?.id
        val isUponThem = camera.distanceTo(middleOf(portal.place, inFront = true)) < IN_THE_FACE_WITHIN
        return isTheirs && isUponThem && minecraft.options.cameraType.isFirstPerson
    }

    /** What a quad is part of, and how `blink_portal.vsh` is told so. */
    private enum class Part(val told: Float) {
        PORTAL(0.0f),

        /** Where a mote has landed, lying on the ground. */
        GLOW(0.5f),
        MOTE(1.0f),
    }

    /**
     * Writes corners given in the world into [buffer], which wants them from the camera; in one flat colour where they
     * are what lies [behind] something.
     */
    private class Drawn(
        val pose: PoseStack.Pose,
        val buffer: VertexConsumer,
        val camera: Vec3,
        val behind: Boolean = false,
    ) {
        fun corner(at: Vec3, across: Float, up: Float, part: Part, solid: Float, strength: Float) {
            buffer.addVertex(
                pose,
                (at.x - camera.x).toFloat(), (at.y - camera.y).toFloat(), (at.z - camera.z).toFloat(),
            )
                .setUv(across, up)
                // As `blink_portal.vsh` reads it.
                .setColor(part.told, solid, if (behind) 1.0f else 0.0f, strength)
        }

        /** A quad about [middle], [side] and [rise] being how far it reaches each way. */
        fun quad(middle: Vec3, side: Vec3, rise: Vec3, part: Part, solid: Float, strength: Float) {
            corner(middle.subtract(side).subtract(rise), -1.0f, -1.0f, part, solid, strength)
            corner(middle.add(side).subtract(rise), 1.0f, -1.0f, part, solid, strength)
            corner(middle.add(side).add(rise), 1.0f, 1.0f, part, solid, strength)
            corner(middle.subtract(side).add(rise), -1.0f, 1.0f, part, solid, strength)
        }
    }

    private fun oval(drawn: Drawn, middle: Vec3, place: Place, size: Float, solid: Float, strength: Float) {
        if (size <= 0.0f) return
        val side = acrossOf(place).scale(HALF_WIDTH * size)
        val rise = Vec3(0.0, HALF_HEIGHT * size, 0.0)
        drawn.quad(middle, side, rise, Part.PORTAL, solid, strength)
    }

    /**
     * Motes shed by the portal, sinking steadily to the ground and glowing there a moment. Each is wholly a matter of
     * how many times over they have [fallen], so none is kept: it falls from a place of its own each round, lands,
     * rests, and falls again.
     */
    private fun motes(drawn: Drawn, place: Place, fallen: Double, strength: Float) {
        val across = acrossOf(place)
        val forward = forwardOf(place)
        val middle = middleOf(place)
        for (mote in 0..<MOTES) {
            val turn = fallen + mote.toDouble() / MOTES
            val which = floor(turn).toInt()
            val since = (turn - which) * roundTime()
            val along = scattered(mote, which, ALONG) * 2.0 - 1.0
            val below = sqrt(1.0 - along * along) * scattered(mote, which, BELOW)
            val start = middle
                .add(across.scale(along * HALF_WIDTH * SHED_WITHIN))
                .add(forward.scale((scattered(mote, which, OUT) * 2.0 - 1.0) * SHED_OUT))
                .subtract(0.0, below * HALF_HEIGHT * SHED_WITHIN, 0.0)
            val landsAfter = (start.y - ground) / MOTE_SPEED
            val sinceLanding = since - landsAfter
            if (landsAfter < 0.0 || sinceLanding > GLOWS_FOR) continue
            if (sinceLanding < 0.0) {
                val appearing = (since / APPEARS_OVER).coerceAtMost(1.0).toFloat()
                moteAt(drawn, start.subtract(0.0, since * MOTE_SPEED, 0.0), across, strength * appearing)
            } else if (isOverGround) {
                val fading = (1.0 - sinceLanding / GLOWS_FOR).toFloat()
                val at = Vec3(start.x, ground + OFF_THE_GROUND, start.z)
                drawn.quad(at, EAST.scale(GLOW_REACH), SOUTH.scale(GLOW_REACH), Part.GLOW, 0.0f, strength * fading)
            }
        }
    }

    /** One mote at [at], turned to the camera; [across] serves for one the camera is straight over or under. */
    private fun moteAt(drawn: Drawn, at: Vec3, across: Vec3, strength: Float) {
        val toCamera = drawn.camera.subtract(at).normalize()
        val flat = sqrt(toCamera.x * toCamera.x + toCamera.z * toCamera.z)
        val side = if (flat < DIRECTLY_OVER) across else Vec3(-toCamera.z / flat, 0.0, toCamera.x / flat)
        val rise = toCamera.cross(side)
        drawn.quad(at, side.scale(MOTE_REACH), rise.scale(MOTE_REACH), Part.MOTE, 0.0f, strength)
    }

    /** How many ticks a mote takes to sink from the ghost's middle to the ground, glow there, and rest. */
    private fun roundTime(): Double {
        val drop = ((ghost?.let(::middleOf)?.y ?: ground) - ground).coerceAtLeast(0.0)
        return drop / MOTE_SPEED + GLOWS_FOR + RESTS_FOR
    }

    /** A number from nought to one, settled for [mote] on its [round]th fall, and another for each thing [asked]. */
    private fun scattered(mote: Int, round: Int, asked: Int): Double =
        Mth.frac(sin(mote * 12.9898 + round * 78.233 + asked * 37.719) * 43758.5453)

    private fun forwardOf(place: Place): Vec3 {
        val turned = place.yaw * Mth.DEG_TO_RAD
        return Vec3(-sin(turned).toDouble(), 0.0, cos(turned).toDouble())
    }

    private fun acrossOf(place: Place): Vec3 {
        val forward = forwardOf(place)
        return Vec3(forward.z, 0.0, -forward.x)
    }

    /**
     * The middle of a portal: a little behind whoever comes out of it, so they stand before it and not in it, or as
     * little [inFront] of whoever goes in, which keeps it out of a wall they stand against.
     */
    private fun middleOf(place: Place, inFront: Boolean = false): Vec3 {
        val forward = if (inFront) OFF_THE_WEARER else -OFF_THE_WEARER
        return place.feet.add(0.0, MIDDLE_OVER_THE_FEET, 0.0).add(forwardOf(place).scale(forward))
    }

    /** Everything but how it blends and tests depth, as `SandColumnRenderer`'s, which says why each line is there. */
    private val SHARED: RenderPipeline.Snippet = RenderPipeline.builder()
        .withVertexShader("blink_portal".location())
        .withFragmentShader("blink_portal".location())
        .withBindGroupLayout(
            BindGroupLayout.builder()
                .withUniform("DynamicTransforms", UniformType.UNIFORM_BUFFER)
                .withUniform("Projection", UniformType.UNIFORM_BUFFER)
                .withUniform("Globals", UniformType.UNIFORM_BUFFER)
                .withUniform("Fog", UniformType.UNIFORM_BUFFER)
                .build(),
        )
        .withCull(false)
        .withVertexBinding(ONLY_VERTEX_BINDING, DefaultVertexFormat.POSITION_TEX_COLOR)
        .withPrimitiveTopology(PrimitiveTopology.QUADS)
        .buildSnippet()

    // NeoForge deprecates these for an extension of its own, which common cannot call.
    @Suppress("DEPRECATION")
    private val OPEN_PORTAL: RenderType = RenderType.create(
        "age_blink_portal",
        RenderSetup.builder(
            RenderPipeline.builder(SHARED)
                .withLocation("pipeline/blink_portal".location())
                .withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
                .withDepthStencilState(DepthStencilState.DEFAULT)
                .build(),
        )
            .setOitPipelines(OitPipelineSet.builder("blink_portal", RenderPipeline.builder(SHARED)).build())
            .createRenderSetup(),
    )

    /**
     * How the ghost is drawn: [inView] where nothing is in front of it and [behind] where something is, neither settling
     * any depth. Nearer is greater on 26.3, so [behind] passes only what lies behind what is drawn there.
     */
    private class GhostDrawnAs(name: String) {
        val inView: RenderType = ghostTested(name, DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
        val behind: RenderType = ghostTested("${name}_behind", DepthStencilState(CompareOp.LESS_THAN, false))
    }

    /** The ghost with the water's surface between it and the camera, and with none ([WaterSurface]). */
    private val GHOST_THROUGH_WATER = GhostDrawnAs("blink_ghost")
    private val GHOST_OVER_WATER = GhostDrawnAs("blink_ghost_over_water").also {
        DrawnOverWater.add(it.inView)
        DrawnOverWater.add(it.behind)
    }

    @Suppress("DEPRECATION")
    private fun ghostTested(name: String, depth: DepthStencilState): RenderType = RenderType.create(
        "age_$name",
        RenderSetup.builder(
            RenderPipeline.builder(SHARED)
                .withLocation("pipeline/$name".location())
                .withColorTargetState(ColorTargetState(BlendFunction.TRANSLUCENT))
                .withDepthStencilState(depth)
                .build(),
        )
            .setOitPipelines(
                OitPipelineSet.builder(name, RenderPipeline.builder(SHARED))
                    .withDepthBoundsModifier { it.withDepthStencilState(depth) }
                    .withTransmittanceModifier { it.withDepthStencilState(depth) }
                    .withAccumulateModifier { it.withDepthStencilState(depth) }
                    .build(),
            )
            .createRenderSetup(),
    )

    /** A portal is whole from [PhasmiumBlink.OPENS_FOR_TICKS] to the first of these, and takes the second to close. */
    private const val CLOSES_FROM_TICK = 5
    private const val CLOSES_FOR_TICKS = 5

    private const val GHOST_OPENS_OVER = 3
    private const val GHOST_CLOSES_OVER = 3

    /** How far the ghost's place may move in a tick and still glide there. */
    private const val GLIDES_WITHIN = 3.0

    /** How strong the ghost is. */
    private const val GHOST_STRENGTH = 1.0f

    private const val IN_THE_FACE_WITHIN = 1.5

    /** How near the camera the ghost is gone, and from where it is whole. */
    private const val GONE_WITHIN = 0.6
    private const val WHOLE_FROM = 2.0

    /** A portal's reach from its middle, less what its rough edge bites. `blink_portal.fsh` counts its pixels. */
    private const val HALF_WIDTH = 0.8
    private const val HALF_HEIGHT = 1.25
    private const val MIDDLE_OVER_THE_FEET = 1.0

    /** Less than half the wearer's width. */
    private const val OFF_THE_WEARER = 0.25

    private const val LOOKS_DOWN_FROM = 0.1
    private const val LOOKS_DOWN = 32.0

    private const val MOTES = 16

    /** How fast a mote sinks, in blocks a tick, and how far it reaches from its middle. */
    private const val MOTE_SPEED = 0.35
    private const val MOTE_REACH = 0.1
    private const val APPEARS_OVER = 2.0

    /** How long the glow of a mote landed lasts, in ticks, and how far it reaches. */
    private const val GLOWS_FOR = 8.0
    private const val GLOW_REACH = 0.35

    /** Enough that the ground does not flicker through a glow lying on it. */
    private const val OFF_THE_GROUND = 0.02

    /** How long a mote waits before it falls again, in ticks. */
    private const val RESTS_FOR = 2.0

    /** How far out the motes leave the oval, as a share of its reach, and how far before and behind it in blocks. */
    private const val SHED_WITHIN = 0.82
    private const val SHED_OUT = 0.3
    private const val DIRECTLY_OVER = 1.0e-3

    private val EAST = Vec3(1.0, 0.0, 0.0)
    private val SOUTH = Vec3(0.0, 0.0, 1.0)

    /** What is asked of [scattered] for where a mote falls from. */
    private const val ALONG = 0
    private const val BELOW = 1
    private const val OUT = 2
}
