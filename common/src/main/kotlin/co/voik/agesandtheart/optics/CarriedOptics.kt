package co.voik.agesandtheart.optics

import co.voik.agesandtheart.compat.CarriedBlocksView
import co.voik.agesandtheart.compat.CarriedStructure
import co.voik.agesandtheart.content.Arcs
import co.voik.agesandtheart.content.AstriteGolem
import co.voik.agesandtheart.content.RimeColour
import co.voik.agesandtheart.location
import co.voik.agesandtheart.platform.Services
import co.voik.agesandtheart.station.MachineNeed
import io.netty.buffer.ByteBuf
import java.util.Optional
import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo

/**
 * An emitter, a dispersion lens or a capacitor at work while something carries it, from the light of the collectors and
 * capacitors carried with it over the conduits between them. Each is kept for as long as its block is carried, and ticked
 * on the server.
 *
 * Nothing else puts light into a network being carried: no beam reaches into one, and a collector gives its light only to a
 * conduit it is joined to.
 */
sealed class CarriedOptic(protected val at: BlockPos) {
    private var told: CarriedShine? = null

    abstract fun tick(level: ServerLevel, structure: CarriedStructure)

    /** Puts out what it lit and burnt, as when it is set down. */
    abstract fun putOut(level: ServerLevel, structure: CarriedStructure)

    /** The light its networks give it, or null while they are dark or a signal on board puts it out. */
    protected fun lightFor(level: ServerLevel, structure: CarriedStructure, blocks: CarriedBlocksView): Light? =
        if (blocks.hasNeighborSignal(at)) null else LightNetworks.lightFor(OnBoard(level, structure, blocks), at)

    /**
     * Tells whoever sees [structure] what light it shines, as that changes, and again every so often for whoever has
     * come to see it since. They follow the light themselves, so it keeps up with what carries it.
     */
    protected fun tell(level: ServerLevel, structure: CarriedStructure, light: Light?) {
        val shine = light?.let(CarriedShine::of)
        val isDueAgain = shine != null && level.gameTime % TOLD_EVERY == 0L
        if (shine == told && !isDueAgain) return
        told = shine
        val telling = CarriedShinePayload(structure.carrier.id, at, shine)
        for (player in level.chunkSource.chunkMap.getPlayers(structure.carrier.chunkPosition(), false)) {
            Services.NETWORK.sendToPlayer(player, telling)
        }
    }

    /**
     * The place the world knows it by as a source of light, the same wherever it is carried to: one of its own far above
     * any world, where no block can stand and be taken for it.
     */
    protected fun knownBy(structure: CarriedStructure): BlockPos = at.above(ABOVE_ANY_WORLD + structure.carrier.id * EACH_ITS_OWN)

    /** The blocks of [structure] as networks are laid through them. */
    protected class OnBoard(
        private val level: ServerLevel, private val structure: CarriedStructure, override val blocks: BlockGetter,
    ) : LightNetworks.LitBlocks {
        override val place: Any get() = structure.carrier
        override val now: Long = level.gameTime
        override fun isKnown(pos: BlockPos): Boolean = true
        override fun storedIn(capacitor: BlockPos): Int = structure.blocks[capacitor]?.nbt()?.getIntOr(CapacitorBlockEntity.STORED_KEY, 0) ?: 0
        override fun lightPutIn(endpoint: LightNetworks.Endpoint, refusing: Set<BlockPos>): Light? {
            val isACollector = blocks.getBlockState(endpoint.pos).block is SunlightCollectorBlock
            return if (isACollector) GatheredSunlight.carried(level, structure, endpoint.pos) else null
        }

        override fun receiverTakesLight(receiver: BlockPos): Boolean = false

        /** Kept in what it has saved, so it is set down with what is left; shown only as its fill changes, which redraws the structure. */
        override fun store(capacitor: BlockPos, share: Int) {
            val was = structure.blocks[capacitor] ?: return
            val saved = was.nbt() ?: CompoundTag()
            saved.putInt(CapacitorBlockEntity.STORED_KEY, share)
            val filled = was.state().setValue(CapacitorBlock.FILL, CapacitorBlock.fillFor(share.toDouble() / CapacitorBlock.CAPACITY))
            if (filled != was.state() || was.nbt() == null) structure.replace(StructureBlockInfo(capacitor, filled, saved), seen = filled != was.state())
        }
    }

    companion object {
        /** How often whoever sees one shining is told of it again, and how long after they take it to have gone out. */
        const val TOLD_EVERY = 20L
        const val FORGOTTEN_AFTER = TOLD_EVERY * 3

        private const val ABOVE_ANY_WORLD = 1 shl 16

        /** How far apart two structures' places lie: more than the tallest either could be. */
        private const val EACH_ITS_OWN = 1 shl 10

        fun of(state: BlockState, at: BlockPos): CarriedOptic? = when (state.block) {
            is AstriteEmitterBlock -> CarriedEmitter(at)
            is DispersionLensBlock -> CarriedLens(at)
            is CapacitorBlock -> CarriedCapacitor(at)
            else -> null
        }
    }
}

/**
 * An emitter being carried, its laser aimed wherever what carries it turns it ([AimedLaser]), in the colour of the
 * crystal slotted in it and armed by arc crystal on board, which pays for what it burns. Facing a conduit it fires nothing.
 */
class CarriedEmitter(at: BlockPos) : CarriedOptic(at), ArmedBeams.PaysForBurning {
    private val burning = ArmedBeams.Burning(payerAt = { _, _ -> this })
    private var arc: Arc? = null
    private var carriedBy: CarriedStructure? = null
    override var burntSincePaid = 0

    override fun tick(level: ServerLevel, structure: CarriedStructure) {
        carriedBy = structure
        val blocks = CarriedBlocksView(structure)
        val state = blocks.getBlockState(at)
        if (state.block !is AstriteEmitterBlock) return putOut(level, structure)
        val front = state.getValue(AstriteEmitterBlock.FACING)
        val laser = laserOf(level, structure, blocks, state)
        val path = if (laser == null) AimedPath.DARK else AimedLaser.trace(level, structure, at, front, laser)
        AimedLaser.deliver(level, knownBy(structure), path)
        ArmedBeams.harm(level, path.runs)
        Daylight.burnAlong(level, path.runs)
        AstriteGolem.chargeAlong(level, path.runs)
        burnWhat(level, path)
        tell(level, structure, laser)
    }

    private fun laserOf(level: ServerLevel, structure: CarriedStructure, blocks: CarriedBlocksView, state: BlockState): Light? {
        val ahead = blocks.getBlockState(at.relative(state.getValue(AstriteEmitterBlock.FACING)))
        if (ahead.block is OpticalConduitBlock) return null
        val fed = lightFor(level, structure, blocks) ?: return null
        if (arc == null || level.gameTime % ArmedBeams.COUNTED_EVERY == 0L) arc = ArmedBeams.arcFrom(blocks, at)
        val crystal = state.getValue(AstriteEmitterBlock.CRYSTAL).colour
        return fed.copy(colour = crystal ?: fed.colour, arc = arc, focusedBy = setOf(knownBy(structure)))
    }

    private fun burnWhat(level: ServerLevel, path: AimedPath) {
        val hit = path.hit
        val arc = hit?.light?.arc
        if (hit == null || arc == null || !hit.light.burns) return burning.burn(level, emptyMap())
        val rate = hit.light.intensity.toFloat() / Light.FULL * arc.power
        burning.burn(level, mapOf(hit.pos to ArmedBeams.Burn(hit.at, arc, rate)))
    }

    override fun spendACharge(level: ServerLevel) {
        val structure = carriedBy ?: return
        val blocks = CarriedBlocksView(structure)
        Arcs.spendACharge(structure, MachineNeed.POWER.meetingAround(blocks, listOf(at)))
        arc = ArmedBeams.arcFrom(blocks, at)
    }

    override fun putOut(level: ServerLevel, structure: CarriedStructure) {
        burning.stopAll(level)
        tell(level, structure, null)
    }
}

/**
 * A dispersion lens being carried, its cone thrown wherever what carries it turns it. It casts again only once it has
 * moved or turned far enough to light anything else, or when what it laid would go out, since every cast lights the
 * world afresh.
 */
class CarriedLens(at: BlockPos) : CarriedOptic(at) {
    private val thrown = ThrownCone(ArmedBeams.Burning(paysOncePerStep = true))
    private var lastCast: Cone? = null
    private var lastCastAt = 0L
    private var lastFelt = 0L

    override fun tick(level: ServerLevel, structure: CarriedStructure) {
        val blocks = CarriedBlocksView(structure)
        val state = blocks.getBlockState(at)
        val fed = if (state.block is DispersionLensBlock) lightFor(level, structure, blocks) else null
        if (fed == null) return putOut(level, structure)
        val cone = Dispersion.coneOf(structure, at, state, Dispersion.dispersed(fed))
        if (isDue(level, cone)) {
            thrown.cast(level, cone, fed, holder = knownBy(structure))
            lastCast = cone
            lastCastAt = level.gameTime
            showInState(structure, state, SlottedCrystal.of(fed.colour))
        }
        val sinceFelt = level.gameTime - lastFelt
        if (sinceFelt >= Dispersion.CAST_EVERY) {
            thrown.feltIn(level, cone, fed, ticks = Dispersion.CAST_EVERY)
            lastFelt = level.gameTime
        }
        tell(level, structure, fed)
    }

    private fun isDue(level: ServerLevel, cone: Cone): Boolean {
        val last = lastCast
        if (!thrown.isShining || last == null) return true
        val since = level.gameTime - lastCastAt
        val endNow = cone.origin.add(cone.forward.scale(cone.reach))
        val endThen = last.origin.add(last.forward.scale(last.reach))
        val hasMoved = maxOf(cone.origin.distanceTo(last.origin), endNow.distanceTo(endThen)) >= LIGHTS_SOMETHING_ELSE
        return since >= Dispersion.CAST_EVERY || (hasMoved && since >= CAST_AT_MOST_EVERY)
    }

    private fun showInState(structure: CarriedStructure, state: BlockState, shining: SlottedCrystal) {
        if (state.getValue(DispersionLensBlock.SHINING) == shining) return
        val was = structure.blocks[at] ?: return
        structure.replace(StructureBlockInfo(at, state.setValue(DispersionLensBlock.SHINING, shining), was.nbt()), seen = true)
    }

    override fun putOut(level: ServerLevel, structure: CarriedStructure) {
        if (thrown.isShining) thrown.putOut(level, holder = knownBy(structure))
        val state = structure.blocks[at]?.state()
        if (state?.block is DispersionLensBlock) showInState(structure, state, SlottedCrystal.NONE)
        tell(level, structure, null)
    }

    private companion object {
        /** How far, in blocks, the lens or the end of its cone moves before it casts again, and the fewest ticks between casts. */
        const val LIGHTS_SOMETHING_ELSE = 1.0
        const val CAST_AT_MOST_EVERY = 5L
    }
}

/** A capacitor being carried, filling from the collectors on board whether or not anything there is taking light. */
class CarriedCapacitor(at: BlockPos) : CarriedOptic(at) {
    override fun tick(level: ServerLevel, structure: CarriedStructure) =
        LightNetworks.settleAround(OnBoard(level, structure, CarriedBlocksView(structure)), at)

    override fun putOut(level: ServerLevel, structure: CarriedStructure) = Unit
}

/**
 * The light a carried optic shines, as clients draw it: how many full lights it is drawn as, its colour, and what it
 * hurts a hit where it is armed.
 */
data class CarriedShine(val strength: Int, val colour: RimeColour, val hurts: Float, val burns: Boolean) {

    /** A light that is drawn as this is, for a client to follow. */
    fun light(): Light {
        val intensity = if (strength > 0) strength * Light.FULL else LESS_THAN_FULL
        val arc = if (hurts > 0f) Arc(burns, hurts, armedBy = BlockPos.ZERO) else null
        return Light(intensity, colour, arc)
    }

    companion object {
        private const val LESS_THAN_FULL = Light.FULL / 2

        fun of(light: Light): CarriedShine =
            CarriedShine(BeamSegment.strengthOf(light), light.colour, light.arc?.takeIf { light.harms }?.hurts ?: 0f, light.burns)

        val STREAM_CODEC: StreamCodec<ByteBuf, CarriedShine> = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, CarriedShine::strength,
            ByteBufCodecs.idMapper({ RimeColour.entries[it] }, RimeColour::ordinal), CarriedShine::colour,
            ByteBufCodecs.FLOAT, CarriedShine::hurts,
            ByteBufCodecs.BOOL, CarriedShine::burns,
            ::CarriedShine,
        )
    }
}

/** What the optic at [at] among the blocks the entity [carrier] carries shines now, or null where it has gone dark. */
data class CarriedShinePayload(val carrier: Int, val at: BlockPos, val shine: CarriedShine?) : CustomPacketPayload {

    override fun type(): CustomPacketPayload.Type<CarriedShinePayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<CarriedShinePayload> = CustomPacketPayload.Type("carried_shine".location())

        val STREAM_CODEC: StreamCodec<ByteBuf, CarriedShinePayload> = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, CarriedShinePayload::carrier,
            BlockPos.STREAM_CODEC, CarriedShinePayload::at,
            ByteBufCodecs.optional(CarriedShine.STREAM_CODEC), { Optional.ofNullable(it.shine) },
            { carrier, at, shine -> CarriedShinePayload(carrier, at, shine.orElse(null)) },
        )
    }
}
