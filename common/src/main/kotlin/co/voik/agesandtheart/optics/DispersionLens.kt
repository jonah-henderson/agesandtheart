package co.voik.agesandtheart.optics

import co.voik.agesandtheart.compat.CarriedStructure
import co.voik.agesandtheart.content.RimeColour
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.core.registries.Registries
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.util.RandomSource
import net.minecraft.util.StringRepresentable
import net.minecraft.world.InteractionResult
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.BaseEntityBlock
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.DirectionalBlock
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityTicker
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.level.block.state.properties.IntegerProperty
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

/**
 * Which of a dispersion lens's models: the housing and its middle lens, which the world draws, or a set of petals its
 * renderer slides out once the aperture reaches [opensAt] and back in below it ([PetalMotion]).
 */
enum class LensPiece(private val serializedName: String, val opensAt: Int) : StringRepresentable {
    HOUSING("housing", 0),
    SIDE_PETALS("side_petals", 1),
    UPRIGHT_PETALS("upright_petals", 2),
    DIAGONAL_PETALS("diagonal_petals", 3),
    ;

    override fun getSerializedName(): String = serializedName

    companion object {
        val PETALS: List<LensPiece> = entries - HOUSING
    }
}

/**
 * How far each set of a lens's petals is slid out, from 0, all inside it, to 1, where modelled: each moves at a steady
 * pace toward what its aperture opens, taking [SLIDE_NANOS] from one to the other. Kept on the client; the first look
 * shows them where they are, without sliding.
 */
class PetalMotion {
    private val slidOut = mutableMapOf<LensPiece, Float>()
    private var lastNanos: Long? = null

    /** How far each of [LensPiece.PETALS] is slid out now, for [aperture]. */
    fun slidOutNow(aperture: Int, nowNanos: Long): Map<LensPiece, Float> {
        val step = lastNanos?.let { ((nowNanos - it) / SLIDE_NANOS).toFloat() } ?: Float.POSITIVE_INFINITY
        lastNanos = nowNanos
        for (petals in LensPiece.PETALS) {
            val target = if (aperture >= petals.opensAt) 1f else 0f
            val shown = slidOut[petals] ?: target
            slidOut[petals] = if (shown < target) (shown + step).coerceAtMost(target) else (shown - step).coerceAtLeast(target)
        }
        return slidOut.toMap()
    }

    private companion object {
        const val SLIDE_NANOS = 500_000_000.0
    }
}

/**
 * An astrite dispersion lens: light reaching it at its back, by a beam or through a conduit, spread out of its front
 * over a cone as real light, laid in the air before every surface the cone
 * reaches ([DispersedLightBlock]). Spreading costs half the light ([Dispersion.dispersed]), and how far the cone
 * reaches follows what is left and how wide its aperture is, which an empty hand turns. An armed laser hurts what
 * stands in the cone and a burning one burns every surface it lights, each more gently than the laser would, and
 * daylight still at full strength once spread burns what daylight burns ([Daylight]). A redstone signal puts it out.
 *
 * Set ahead of a slide carousel as its lens, its aperture counts as that many layers of glass, and the distance from the
 * carousel sizes the picture as glass's does; that is the carousel's light, drawn on the client, and lays no light of
 * its own.
 */
class DispersionLensBlock(properties: Properties) : BaseEntityBlock(properties) {

    init {
        registerDefaultState(
            stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(APERTURE, 0)
                .setValue(SHINING, SlottedCrystal.NONE)
                .setValue(PIECE, LensPiece.HOUSING),
        )
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING, APERTURE, SHINING, PIECE)
    }

    override fun rotate(state: BlockState, rotation: Rotation): BlockState = state.setValue(FACING, rotation.rotate(state.getValue(FACING)))

    override fun mirror(state: BlockState, mirror: Mirror): BlockState = rotate(state, mirror.getRotation(state.getValue(FACING)))

    /** Shining away from its placer, or out of a conduit it is put against. */
    override fun getStateForPlacement(context: BlockPlaceContext): BlockState =
        OpticalConduitBlock.turnedToJoin(defaultBlockState().setValue(FACING, context.nearestLookingDirection), context, FACING)

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape =
        SHAPES.getValue(state.getValue(FACING))

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = DispersionLensBlockEntity(pos, state)

    override fun <T : BlockEntity> getTicker(level: Level, state: BlockState, type: BlockEntityType<T>): BlockEntityTicker<T>? =
        if (level.isClientSide) null
        else createTickerHelper(type, Optics.DISPERSION_LENS_ENTITY) { tickedIn, _, _, lens -> lens.tick(tickedIn as ServerLevel) }

    /** An empty hand opens the aperture a step wider, or a step narrower while sneaking, round and round. */
    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hitResult: BlockHitResult): InteractionResult {
        if (!player.mainHandItem.isEmpty) return InteractionResult.PASS
        if (level.isClientSide) return InteractionResult.SUCCESS
        val turnedTo = Dispersion.nextAperture(state.getValue(APERTURE), wider = !player.isSecondaryUseActive)
        level.setBlock(pos, state.setValue(APERTURE, turnedTo), UPDATE_ALL)
        level.playSound(null, pos, SoundEvents.SPYGLASS_USE, SoundSource.BLOCKS, 1f, 1f)
        return InteractionResult.SUCCESS
    }

    companion object {
        val FACING: EnumProperty<Direction> = DirectionalBlock.FACING

        /** How far it is open, from nought, the narrowest: how many sets of petals it has slid out ([LensPiece]). */
        val APERTURE: IntegerProperty = IntegerProperty.create("aperture", 0, Dispersion.APERTURES - 1)

        /** The colour of the light it is shining, which its glass shows, or none while it is dark. */
        val SHINING: EnumProperty<SlottedCrystal> = EnumProperty.create("shining", SlottedCrystal::class.java)

        /** Which of its models: the housing the world draws, or a set of petals its renderer slides. */
        val PIECE: EnumProperty<LensPiece> = EnumProperty.create("piece", LensPiece::class.java)

        fun isShining(state: BlockState): Boolean = state.getValue(SHINING) != SlottedCrystal.NONE

        /** The one side a conduit joins it by: its back. */
        fun conduitSide(state: BlockState): Direction = state.getValue(FACING).opposite

        /**
         * Its shape facing north, in pixels from the north face: the glass across its front, the housing behind it, and
         * the housing narrowing in steps to the port at its back.
         */
        private val FACING_NORTH: List<Box> = listOf(
            Box(halfWidth = 3.0, near = 0.0, far = 1.0),
            Box(halfWidth = 8.0, near = 1.0, far = 12.0),
            Box(halfWidth = 7.0, near = 12.0, far = 14.0),
            Box(halfWidth = 6.0, near = 14.0, far = 15.0),
            Box(halfWidth = 4.0, near = 15.0, far = 16.0),
        )

        private val SHAPES: Map<Direction, VoxelShape> = Direction.entries.associateWith { front ->
            FACING_NORTH.map { box -> box.facing(front) }.reduce(Shapes::or)
        }
    }

    /** A square [halfWidth] about the middle of the front, from [near] to [far] back from it, in pixels. */
    private data class Box(val halfWidth: Double, val near: Double, val far: Double) {
        fun facing(front: Direction): VoxelShape {
            fun along(axis: Direction.Axis): Pair<Double, Double> = when {
                axis != front.axis -> MIDDLE - halfWidth to MIDDLE + halfWidth
                front.axisDirection == Direction.AxisDirection.POSITIVE -> EDGE - far to EDGE - near
                else -> near to far
            }
            val (x1, x2) = along(Direction.Axis.X)
            val (y1, y2) = along(Direction.Axis.Y)
            val (z1, z2) = along(Direction.Axis.Z)
            return Block.box(x1, y1, z1, x2, y2, z2)
        }

        private companion object {
            const val MIDDLE = 8.0
            const val EDGE = 16.0
        }
    }
}

/**
 * What a lens does with the light it is throwing: the lights it has laid, what its cone burns and whom it hurts. Laying
 * and letting go name the lens as the [holder][DispersedLights] of its lights. Never saved: a light no lens holds goes
 * out by itself.
 */
class ThrownCone(private val burning: ArmedBeams.Burning) {
    /** The lights it has laid, as last cast. */
    private var laid: Set<BlockPos> = emptySet()

    /** The surfaces its cone reached, as last cast. */
    private var lit: List<LitSurface> = emptyList()

    var isShining = false
        private set

    /** Casts [cone] of what [fed] gives, laying lights where it reaches now and letting go of those where it no longer does. */
    fun cast(level: ServerLevel, cone: Cone, fed: Light, holder: BlockPos): Cast {
        val cast = Dispersion.cast(level, cone)
        val holdUntil = level.gameTime + Dispersion.HELD_FOR
        for (gone in laid - cast.spots) DispersedLights.letGo(level, gone, holder)
        laid = cast.spots.filter { spot -> DispersedLights.lay(level, spot, fed.colour, holder, holdUntil) }.toSet()
        lit = cast.surfaces
        isShining = true
        return cast
    }

    /** Hurts and burns whoever stands in [cone], as [ticks] ticks of it would. */
    fun feltIn(level: ServerLevel, cone: Cone, fed: Light, ticks: Long) {
        if (fed.harms) harm(level, cone, fed)
        if (Daylight.isDaylight(Dispersion.dispersed(fed))) {
            Daylight.burnIn(level, cone.bounds, ticks) { creature -> isLitBy(level, cone, creature) }
        }
    }

    fun putOut(level: ServerLevel, holder: BlockPos) {
        isShining = false
        for (light in laid) DispersedLights.letGo(level, light, holder)
        laid = emptySet()
        lit = emptyList()
        burning.burn(level, emptyMap())
    }

    /** Hurts every creature the cone reaches, by [Dispersion.hurtFor] what the laser would. */
    private fun harm(level: ServerLevel, cone: Cone, fed: Light) {
        val arc = fed.arc ?: return
        val source = DamageSource(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(ArmedBeams.LASER))
        for (creature in level.getEntitiesOfClass(LivingEntity::class.java, cone.bounds)) {
            if (isLitBy(level, cone, creature)) ArmedBeams.hurt(level, creature, source, Dispersion.hurtFor(arc))
        }
    }

    private fun isLitBy(level: ServerLevel, cone: Cone, creature: LivingEntity): Boolean {
        val middle = creature.boundingBox.center
        return cone.contains(middle) && isInSight(level, cone, middle)
    }

    private fun isInSight(level: ServerLevel, cone: Cone, point: Vec3): Boolean {
        val sight = level.clip(ClipContext(cone.origin, point, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()))
        return sight.type == HitResult.Type.MISS
    }

    /** Burns every surface it lights, a burning laser's work shared between them and halved. */
    fun burnOn(level: ServerLevel, fed: Light) {
        val arc = fed.arc
        if (!fed.burns || arc == null || lit.isEmpty()) return burning.burn(level, emptyMap())
        val rate = Dispersion.burnRate(fed, lit.size)
        burning.burn(level, lit.associate { surface -> surface.pos to ArmedBeams.Burn(ArmedBeams.Burn.faceMet(surface.pos, surface.travelling), arc, rate) })
    }
}

class DispersionLensBlockEntity(pos: BlockPos, state: BlockState) :
    BlockEntity(Optics.DISPERSION_LENS_ENTITY, pos, state), TakesBeams, RemembersForLight {

    private val thrown = ThrownCone(ArmedBeams.Burning(paysOncePerStep = true))

    /** Whether a signal put it out last tick, or null before its first. */
    private var wasPutOut: Boolean? = null

    override fun addTo(remembered: RememberedOptic): RememberedOptic =
        remembered.copy(isPutOut = wasPutOut ?: remembered.isPutOut)

    /** How far its petals are slid out, as clients draw them. */
    val petals = PetalMotion()

    /** What clients draw of its cone: its colour and how far it runs, or null while it is dark. Never saved. */
    var shown: ShownCone? = null
        private set

    fun tick(level: ServerLevel) {
        val lightHere = LevelLight.of(level)
        lightHere.ticked(level, worldPosition)
        val fed = Light.together(listOfNotNull(lightHere.arrivingAt(level, worldPosition), LightNetworks.lightFor(level, worldPosition)))
        val isPutOut = level.hasNeighborSignal(worldPosition)
        wasPutOut = isPutOut
        if (fed == null || isPutOut) return putOut(level)
        val isDue = !thrown.isShining || (level.gameTime + worldPosition.asLong()) % Dispersion.CAST_EVERY == 0L
        if (isDue) cast(level, fed)
        thrown.burnOn(level, fed)
    }

    private fun cast(level: ServerLevel, fed: Light) {
        val cone = Dispersion.coneOf(worldPosition, blockState, Dispersion.dispersed(fed))
        val cast = thrown.cast(level, cone, fed, holder = worldPosition)
        showInState(level, SlottedCrystal.of(fed.colour))
        show(level, ShownCone(fed.colour, cast.throwLength.toFloat()))
        thrown.feltIn(level, cone, fed, ticks = Dispersion.CAST_EVERY)
    }

    private fun show(level: ServerLevel, cone: ShownCone?) {
        if (cone == shown) return
        shown = cone
        level.sendBlockUpdated(worldPosition, blockState, blockState, Block.UPDATE_CLIENTS)
    }

    /** Its glass shows the colour of the light it shines, or goes dark. */
    private fun showInState(level: ServerLevel, shining: SlottedCrystal) {
        if (blockState.getValue(DispersionLensBlock.SHINING) == shining) return
        level.setBlock(worldPosition, blockState.setValue(DispersionLensBlock.SHINING, shining), Block.UPDATE_CLIENTS)
    }

    /** Lets go of everything it lit, and darkens its glass unless it is being taken away. */
    private fun putOut(level: ServerLevel, isStillStanding: Boolean = true) {
        if (isStillStanding) showInState(level, SlottedCrystal.NONE)
        if (!thrown.isShining) return
        thrown.putOut(level, holder = worldPosition)
        show(level, null)
    }

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        val colour = RimeColour.entries.firstOrNull { it.key == input.getStringOr(SHOWN_COLOUR_KEY, "") }
        shown = colour?.let { ShownCone(it, input.getFloatOr(SHOWN_LENGTH_KEY, 0f)) }
    }

    override fun getUpdatePacket(): Packet<ClientGamePacketListener> = ClientboundBlockEntityDataPacket.create(this)

    override fun getUpdateTag(registries: HolderLookup.Provider): CompoundTag = CompoundTag().apply {
        val cone = shown ?: return@apply
        putString(SHOWN_COLOUR_KEY, cone.colour.key)
        putFloat(SHOWN_LENGTH_KEY, cone.length)
    }

    private companion object {
        const val SHOWN_COLOUR_KEY = "shown_colour"
        const val SHOWN_LENGTH_KEY = "shown_length"
    }

    override fun preRemoveSideEffects(pos: BlockPos, state: BlockState) {
        (level as? ServerLevel)?.let { putOut(it, isStillStanding = false) }
    }
}

/** A lens's cone as clients draw it: its light's [colour], and the [length] it runs before what its middle meets. */
data class ShownCone(val colour: RimeColour, val length: Float)

/** A surface a lens's cone reached, and the way its light was travelling as it did. */
data class LitSurface(val pos: BlockPos, val travelling: Direction)

/** What a lens's cone reached: the [surfaces], and the [spots] in the air before them where light is laid. */
data class Cast(val surfaces: List<LitSurface>, val spots: Set<BlockPos>, val throwLength: Double)

/** A cone of light from [origin] along [forward], [spread] wide for each block it goes, reaching [reach] blocks. */
class Cone(val origin: Vec3, val forward: Vec3, val right: Vec3, val up: Vec3, val spread: Double, val reach: Double) {

    /** A box round all of it. */
    val bounds: AABB get() = AABB(origin, origin.add(forward.scale(reach))).inflate(spread * reach + REACHES_PAST_ITS_EDGE)

    fun contains(point: Vec3): Boolean {
        val from = point.subtract(origin)
        val depth = from.dot(forward)
        val aside = from.subtract(forward.scale(depth)).length()
        return depth > 0.0 && depth <= reach && aside <= depth * spread + REACHES_PAST_ITS_EDGE
    }

    private companion object {
        const val REACHES_PAST_ITS_EDGE = 0.5
    }
}

/**
 * How a dispersion lens spreads light: its apertures, how far each reaches, and the cone cast through the world.
 *
 * The apertures stand for a slide carousel's one to four layers of glass, each further layer half again as wide. Set
 * alone, a lens spreads as glass one block ahead of a slide would, reaching as a spotlight at its narrowest and a
 * floodlight at its widest.
 */
object Dispersion {
    /** A slide half a block wide, one block behind the glass, spreads a quarter of a block for every block it goes. */
    private const val ONE_LAYER = 0.25
    private const val EACH_LAYER = 1.5

    /** How many apertures there are, one for each layer of glass a carousel's lens may have. */
    const val APERTURES = 4

    /** How far the narrowest and the widest reach on half a light, which is what full light in leaves. */
    private const val NARROWEST_REACH = 24.0
    private const val WIDEST_REACH = 8.0
    private const val HALF_A_LIGHT = Light.FULL / 2

    /** Light past three times full reaches no further. */
    private const val MOST_LIGHT_OUT = Light.FULL * 3 / 2

    /** The farthest any lens reaches: the narrowest, on the most light that counts. */
    const val FARTHEST_REACH = NARROWEST_REACH * MOST_LIGHT_OUT / HALF_A_LIGHT

    /** How often a lens casts its cone again, in ticks, and how long what it laid is held for without one. */
    const val CAST_EVERY = 20L
    const val HELD_FOR = CAST_EVERY * 2

    /** Lights are laid at most one in each cube this many blocks on a side, close enough that every lit face is bright. */
    private const val LIGHTS_APART = 2

    /** Rays across the cone for each block of its width where it ends, and the fewest and most. */
    private const val RAYS_A_BLOCK = 2.0
    private const val FEWEST_RAYS_ACROSS = 5
    private const val MOST_RAYS_ACROSS = 65

    /** An armed laser spread hurts half what it would, and never more than a heart. */
    private const val HURTS_SPREAD = 0.5f
    private const val MOST_HURT = 2f

    /** A burning laser spread burns at half its rate, shared between every surface it lights. */
    private const val BURNS_SPREAD = 0.5f

    private const val OFF_THE_FACE = 0.001

    /** How fast each aperture throws whoever rides into it, in blocks a tick: far from the narrowest, a step from the widest. */
    private val THROWS_AT = listOf(3.0, 2.0, 1.2, 0.5)

    /** The light a lens sends out for [fed]: half of it, the price of spreading it. */
    fun dispersed(fed: Light): Light = fed.sharedBetween(2)

    /** How wide [aperture] spreads its light for every block it goes. */
    fun spreadAt(aperture: Int): Double = ONE_LAYER * EACH_LAYER.pow(aperture.coerceIn(0, APERTURES - 1))

    /** How far [out] reaches through [aperture]: from the narrowest's reach to the widest's, as the aperture opens. */
    fun reach(aperture: Int, out: Light): Double {
        val opened = aperture.coerceIn(0, APERTURES - 1).toDouble() / (APERTURES - 1)
        val onHalfALight = NARROWEST_REACH + (WIDEST_REACH - NARROWEST_REACH) * opened
        return onHalfALight * out.intensity.coerceAtMost(MOST_LIGHT_OUT) / HALF_A_LIGHT
    }

    /**
     * How whoever rides light into a lens in [state] is thrown out of it (Jonah): the way they [look] where that is within
     * its cone, or as near to it as the cone goes, and the faster the narrower it is.
     */
    fun throwOutOf(state: BlockState, look: Vec3): Vec3 {
        val aperture = state.getValue(DispersionLensBlock.APERTURE)
        val forward = state.getValue(DispersionLensBlock.FACING).unitVec3
        val ahead = look.dot(forward)
        val aside = look.subtract(forward.scale(ahead))
        val spread = spreadAt(aperture)
        val isWithin = ahead > 0.0 && aside.length() <= ahead * spread
        val way = if (isWithin) look else forward.add(aside.normalize().scale(spread))
        return way.normalize().scale(THROWS_AT[aperture.coerceIn(THROWS_AT.indices)])
    }

    fun nextAperture(aperture: Int, wider: Boolean): Int = Math.floorMod(aperture + if (wider) 1 else -1, APERTURES)

    fun hurtFor(arc: Arc): Float = (arc.hurts * HURTS_SPREAD).coerceAtMost(MOST_HURT)

    /** What each of [surfaces] lit surfaces burns by a tick, of what a full laser armed by the least charged pile does. */
    fun burnRate(fed: Light, surfaces: Int): Float {
        val power = fed.arc?.power ?: 1f
        return fed.intensity.toFloat() / Light.FULL * power * BURNS_SPREAD / surfaces.coerceAtLeast(1)
    }

    /** The cone a lens at [lens] in [state] sends [out] over. */
    fun coneOf(lens: BlockPos, state: BlockState, out: Light): Cone {
        val facing = state.getValue(DispersionLensBlock.FACING)
        val aperture = state.getValue(DispersionLensBlock.APERTURE)
        val forward = Vec3.atLowerCornerOf(facing.unitVec3i)
        val (right, up) = acrossOf(facing)
        val origin = Vec3.atCenterOf(lens).add(forward.scale(0.5 + OFF_THE_FACE))
        return Cone(origin, forward, right, up, spreadAt(aperture), reach(aperture, out))
    }

    /** The same where the lens is at [lens] among [structure]'s blocks: its cone where the structure is and turned as it is. */
    fun coneOf(structure: CarriedStructure, lens: BlockPos, state: BlockState, out: Light): Cone {
        val here = coneOf(lens, state, out)
        return Cone(
            structure.toTheWorld(here.origin),
            structure.turnedToTheWorld(here.forward),
            structure.turnedToTheWorld(here.right),
            structure.turnedToTheWorld(here.up),
            here.spread,
            here.reach,
        )
    }

    private fun acrossOf(facing: Direction): Pair<Vec3, Vec3> =
        if (facing.axis == Direction.Axis.Y) Vec3(1.0, 0.0, 0.0) to Vec3(0.0, 0.0, 1.0)
        else Vec3.atLowerCornerOf(facing.clockWise.unitVec3i) to Vec3(0.0, 1.0, 0.0)

    /** Rays across [cone] to what each first reaches, and a light laid in the air before it, one to each cube. */
    fun cast(level: Level, cone: Cone): Cast {
        val surfaces = LinkedHashMap<BlockPos, LitSurface>()
        val spots = LinkedHashMap<BlockPos, BlockPos>()
        for (direction in raysAcross(cone)) {
            val reached = reached(level, cone.origin, direction, cone.reach) ?: continue
            surfaces.putIfAbsent(reached.surface.pos, reached.surface)
            val before = reached.before ?: continue
            spots.putIfAbsent(cubeOf(before), before)
        }
        return Cast(surfaces.values.toList(), spots.values.toSet(), throwLengthOf(level, cone))
    }

    /** How far the middle of [cone] runs before it reaches something. */
    fun throwLengthOf(level: Level, cone: Cone): Double = reached(level, cone.origin, cone.forward, cone.reach)?.travelled ?: cone.reach

    private fun cubeOf(pos: BlockPos) =
        BlockPos(Math.floorDiv(pos.x, LIGHTS_APART), Math.floorDiv(pos.y, LIGHTS_APART), Math.floorDiv(pos.z, LIGHTS_APART))

    /** The rays of a grid across [cone]'s circle, an odd number across so one runs down its middle. */
    private fun raysAcross(cone: Cone): List<Vec3> {
        val widthWhereItEnds = 2.0 * cone.spread * cone.reach
        val counted = ceil(widthWhereItEnds * RAYS_A_BLOCK).toInt().coerceIn(FEWEST_RAYS_ACROSS, MOST_RAYS_ACROSS)
        val across = counted or 1
        val rays = mutableListOf<Vec3>()
        for (row in 0..<across) {
            for (column in 0..<across) {
                val aside = (2.0 * column / (across - 1) - 1.0)
                val upward = (2.0 * row / (across - 1) - 1.0)
                if (aside * aside + upward * upward > 1.0) continue
                val tilt = cone.right.scale(aside * cone.spread).add(cone.up.scale(upward * cone.spread))
                rays += cone.forward.add(tilt).normalize()
            }
        }
        return rays
    }

    /** What a ray reached, and the last block of open air it crossed before it, where there was one. */
    private data class Reached(val surface: LitSurface, val before: BlockPos?, val travelled: Double)

    /** The first block a ray from [from] along [direction] cannot pass within [reach], stepping block by block. */
    private fun reached(level: Level, from: Vec3, direction: Vec3, reach: Double): Reached? {
        var x = floor(from.x).toInt()
        var y = floor(from.y).toInt()
        var z = floor(from.z).toInt()
        val stepX = if (direction.x > 0) 1 else -1
        val stepY = if (direction.y > 0) 1 else -1
        val stepZ = if (direction.z > 0) 1 else -1
        val deltaX = if (direction.x == 0.0) Double.MAX_VALUE else abs(1.0 / direction.x)
        val deltaY = if (direction.y == 0.0) Double.MAX_VALUE else abs(1.0 / direction.y)
        val deltaZ = if (direction.z == 0.0) Double.MAX_VALUE else abs(1.0 / direction.z)
        var nextX = (if (stepX > 0) x + 1 - from.x else from.x - x) * deltaX
        var nextY = (if (stepY > 0) y + 1 - from.y else from.y - y) * deltaY
        var nextZ = (if (stepZ > 0) z + 1 - from.z else from.z - z) * deltaZ
        val position = BlockPos.MutableBlockPos(x, y, z)
        var before: BlockPos? = if (isOpenAir(level.getBlockState(position))) position.immutable() else null
        while (true) {
            // The face of the block entered, and how far along the ray it is.
            val (travelled, travelling) = when {
                nextX <= nextY && nextX <= nextZ -> { x += stepX; val at = nextX; nextX += deltaX; at to (if (stepX > 0) Direction.EAST else Direction.WEST) }
                nextY <= nextZ -> { y += stepY; val at = nextY; nextY += deltaY; at to (if (stepY > 0) Direction.UP else Direction.DOWN) }
                else -> { z += stepZ; val at = nextZ; nextZ += deltaZ; at to (if (stepZ > 0) Direction.SOUTH else Direction.NORTH) }
            }
            if (travelled > reach) return null
            position.set(x, y, z)
            if (!level.isLoaded(position)) return null
            val state = level.getBlockState(position)
            if (!Beam.passes(state, level, position)) return Reached(LitSurface(position.immutable(), travelling), before, travelled)
            if (isOpenAir(state)) before = position.immutable()
        }
    }

    private fun isOpenAir(state: BlockState): Boolean = state.isAir || state.block is DispersedLightBlock
}

/**
 * Light a dispersion lens laid in the air: invisible, passed through and built over, as bright as daylight, and in the
 * colour of the light the lenses holding it were fed, mixed, which [co.voik.agesandtheart.client.light.TintedLights] casts on what it lights.
 * It goes out by itself once no lens holds it ([DispersedLights]).
 */
class DispersedLightBlock(properties: Properties) : Block(properties) {

    init {
        registerDefaultState(stateDefinition.any().setValue(COLOUR, RimeColour.WHITE))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(COLOUR)
    }

    override fun getRenderShape(state: BlockState): RenderShape = RenderShape.INVISIBLE

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = Shapes.empty()

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, oldState: BlockState, movedByPiston: Boolean) {
        if (!level.isClientSide) level.scheduleTick(pos, this, CHECKED_EVERY)
    }

    override fun tick(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) {
        if (DispersedLights.keep(level, pos)) level.scheduleTick(pos, this, CHECKED_EVERY)
        else level.removeBlock(pos, false)
    }

    companion object {
        val COLOUR: EnumProperty<RimeColour> = EnumProperty.create("colour", RimeColour::class.java)

        const val BRIGHTNESS = 15
        private const val CHECKED_EVERY = 40
    }
}

/**
 * Which lenses hold each dispersed light, in what colour and until when. A light cannot keep this itself, being a block
 * with no entity, so it is kept here per level, never saved: after a restart every light goes out unless a lens lays it
 * again first.
 */
object DispersedLights {
    private data class Claim(val colour: RimeColour, val until: Long)

    // Server-thread only, and let go with the level.
    private val held = WeakHashMap<Level, MutableMap<BlockPos, MutableMap<BlockPos, Claim>>>()

    private fun heldIn(level: Level) = held.getOrPut(level) { mutableMapOf() }

    /**
     * Lays a light at [at] held by [lens] in [colour] until [until], unless something other than air stands there,
     * mixed with the colours of the other lenses holding it.
     */
    fun lay(level: ServerLevel, at: BlockPos, colour: RimeColour, lens: BlockPos, until: Long): Boolean {
        val standing = level.getBlockState(at)
        if (!standing.isAir && standing.block !is DispersedLightBlock) return false
        val holders = heldIn(level).getOrPut(at) { mutableMapOf() }
        holders[lens] = Claim(colour, until)
        show(level, at, holders.values)
        return true
    }

    /** [lens] no longer holds the light at [at], which goes out where nothing else does and takes on what is left. */
    fun letGo(level: ServerLevel, at: BlockPos, lens: BlockPos) {
        val holders = heldIn(level)[at]
        holders?.remove(lens)
        if (holders != null && holders.isNotEmpty()) return show(level, at, holders.values)
        heldIn(level).remove(at)
        if (level.getBlockState(at).block is DispersedLightBlock) level.removeBlock(at, false)
    }

    /** Whether the light at [at] is still held, letting go of the claims past their time and taking on what is left. */
    fun keep(level: ServerLevel, at: BlockPos): Boolean {
        val holders = heldIn(level)[at] ?: return false
        val hadLapsed = holders.values.removeIf { claim -> claim.until < level.gameTime }
        if (holders.isEmpty()) heldIn(level).remove(at)
        else if (hadLapsed) show(level, at, holders.values)
        return holders.isNotEmpty()
    }

    private fun show(level: ServerLevel, at: BlockPos, claims: Collection<Claim>) {
        val colour = Light.mixed(claims.map(Claim::colour))
        val light = Optics.DISPERSED_LIGHT.defaultBlockState().setValue(DispersedLightBlock.COLOUR, colour)
        if (level.getBlockState(at) != light) level.setBlock(at, light, Block.UPDATE_CLIENTS)
    }
}
