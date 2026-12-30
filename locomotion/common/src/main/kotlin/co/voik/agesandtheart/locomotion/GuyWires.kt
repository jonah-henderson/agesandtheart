package co.voik.agesandtheart.locomotion

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import java.util.Optional
import java.util.function.Consumer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.GlobalPos
import net.minecraft.core.HolderLookup
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.tags.ItemTags
import net.minecraft.tags.TagKey
import net.minecraft.util.RandomSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.component.TooltipDisplay
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.ScheduledTickAccess
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.LevelEvent
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.WeatheringCopper
import net.minecraft.world.level.block.WeatheringCopper.WeatherState
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.VoxelShape

/**
 * Guy wires, for decoration: hooks put on the faces of blocks, and wires strung between them from spools, carrying nothing.
 * A spool is used on one hook and then another; each spool covers [BLOCKS_A_SPOOL_COVERS] blocks of the wire, hook to hook,
 * rounded up. Any item in [SPOOLS] strings one, other mods' coils among them.
 */
object GuyWires {
    const val BLOCKS_A_SPOOL_COVERS = 8

    val SPOOLS: TagKey<Item> = TagKey.create(Registries.ITEM, Locomotion.id("guy_wire_spools"))

    /** How far out from the face it is on a hook holds its wires, in blocks. */
    private const val HOOK_REACH = 2.5 / 16

    /** How far across and out from its face a hook stands, in sixteenths. */
    private const val HOOK_FROM = 5.0
    private const val HOOK_TO = 11.0
    private const val HOOK_OUT = 3.0
    private const val SIXTEENTHS = 16.0
    private const val HALF_A_BLOCK = 0.5
    private const val NEARLY_UPRIGHT = 0.99

    /** As vanilla's copper weathers with nothing older beside it, a little slower before it first turns. */
    private const val WEATHERING_CHANCE = 0.05688889f
    private const val UNWEATHERED_SLOWDOWN = 0.75f

    /** A hook in place, and the way it faces out from the face it is on. */
    data class Hook(val at: BlockPos, val facing: Direction) {
        val point: Vec3 get() = pointOf(at, facing)
    }

    /** Where a hook at [at], facing [facing], holds its wires. */
    fun pointOf(at: BlockPos, facing: Direction): Vec3 = Vec3.atCenterOf(at).subtract(facing.unitVec3.scale(HALF_A_BLOCK - HOOK_REACH))

    /** What a hook hangs on, at [at]: any block standing there but another hook. */
    fun canHangOn(level: BlockGetter, at: BlockPos): Boolean {
        val state = level.getBlockState(at)
        return !state.canBeReplaced() && state.block !is GuyWireHookBlock
    }

    fun hookAt(level: BlockGetter, at: BlockPos): Hook? {
        val state = level.getBlockState(at)
        return if (state.block is GuyWireHookBlock) Hook(at, state.getValue(GuyWireHookBlock.FACING)) else null
    }

    fun isASpool(stack: ItemStack): Boolean = stack.`is`(SPOOLS)

    /** The hook [stack] was first used on, where it is still in [level]. */
    fun startedFrom(stack: ItemStack, level: Level): Hook? {
        val started = stack.get(LocomotionContent.GUY_WIRE_FROM) ?: return null
        if (started.dimension() != level.dimension()) return null
        return hookAt(level, started.pos())
    }

    /** How many spools a wire from [from] to [to] takes: one for each [BLOCKS_A_SPOOL_COVERS] of its length, rounded up. */
    fun spoolsFor(from: Hook, to: Hook): Int = spoolsFor(from.point, to.point)

    fun spoolsFor(from: Vec3, to: Vec3): Int {
        val length = ceil(from.distanceTo(to)).toInt()
        return max(1, (length + BLOCKS_A_SPOOL_COVERS - 1) / BLOCKS_A_SPOOL_COVERS)
    }

    /** How many of [spool] [player] has to string with, wherever in the inventory they are. */
    fun spoolsHeld(player: Player, spool: Item): Int {
        if (player.hasInfiniteMaterials()) return Int.MAX_VALUE
        val inventory = player.inventory
        return (0..<inventory.containerSize).sumOf { slot -> inventory.getItem(slot).takeIf { it.`is`(spool) }?.count ?: 0 }
    }

    /** Whether [player] may string a wire from [from] to [to] with [spool]: not strung already, and holding spools enough. */
    fun canString(level: BlockGetter, player: Player, spool: ItemStack, from: Hook, to: Hook): Boolean =
        !isStrungAlready(level, from, to) && spoolsHeld(player, spool.item) >= spoolsFor(from, to)

    private fun isStrungAlready(level: BlockGetter, from: Hook, to: Hook): Boolean =
        (level.getBlockEntity(from.at) as? GuyWireHookBlockEntity)?.wires?.containsKey(to.at) == true

    /** What a spool used on the hook at [at] does: starts a wire there, lets go of one started there, or strings one to it. */
    fun useSpoolOn(at: BlockPos, stack: ItemStack, level: Level, player: Player): InteractionResult {
        val hook = hookAt(level, at) ?: return InteractionResult.PASS
        if (level !is ServerLevel) return InteractionResult.SUCCESS
        val started = startedFrom(stack, level)
        when {
            started == null -> {
                stack.set(LocomotionContent.GUY_WIRE_FROM, GlobalPos.of(level.dimension(), hook.at))
                player.sendOverlayMessage(message("hooked"))
            }
            started.at == hook.at -> letGo(stack)
            else -> string(started, hook, stack, level, player)
        }
        return InteractionResult.SUCCESS
    }

    fun letGo(stack: ItemStack) {
        stack.remove(LocomotionContent.GUY_WIRE_FROM)
    }

    /** A wire strung from [from] to [to] with [stack]; nothing where it is strung already, told so, or where too few spools are held, which the count beside the crosshair shows. */
    private fun string(from: Hook, to: Hook, stack: ItemStack, level: ServerLevel, player: Player) {
        if (isStrungAlready(level, from, to)) return player.sendOverlayMessage(message("already_strung"))
        if (!canString(level, player, stack, from, to)) return
        val near = level.getBlockEntity(from.at) as? GuyWireHookBlockEntity ?: return
        val far = level.getBlockEntity(to.at) as? GuyWireHookBlockEntity ?: return
        val spools = spoolsFor(from, to)
        val spool = BuiltInRegistries.ITEM.getKey(stack.item)
        stack.remove(LocomotionContent.GUY_WIRE_FROM)
        pay(player, stack, spools)
        near.wire(to.at, GuyWire(to.facing, spool, spoolsPaid = spools))
        far.wire(from.at, GuyWire(from.facing, spool, spoolsPaid = spools))
        level.playSound(null, to.at, SoundEvents.LEAD_TIED, SoundSource.BLOCKS, 1.0f, 1.0f)
        player.sendOverlayMessage(message("strung"))
    }

    /** Takes [count] spools like [held] from [player], from [held] first. */
    private fun pay(player: Player, held: ItemStack, count: Int) {
        if (player.hasInfiniteMaterials()) return
        val spool = held.item
        val fromTheHand = minOf(count, held.count)
        held.shrink(fromTheHand)
        var owed = count - fromTheHand
        val inventory = player.inventory
        for (slot in 0..<inventory.containerSize) {
            if (owed == 0) break
            val stack = inventory.getItem(slot).takeIf { it.`is`(spool) } ?: continue
            val taken = minOf(owed, stack.count)
            stack.shrink(taken)
            owed -= taken
        }
    }

    /** The spools a wire took, given back at [at]. */
    fun dropSpools(level: ServerLevel, at: BlockPos, wire: GuyWire) {
        val spool = BuiltInRegistries.ITEM.getOptional(wire.spool).orElse(null) ?: return
        Block.popResource(level, at, ItemStack(spool, wire.spoolsPaid))
    }

    /** Sets the wire between [one] and [other] to what [change] makes of it, at both its hooks. */
    fun changeWire(level: Level, one: BlockPos, other: BlockPos, change: (GuyWire) -> GuyWire) {
        val near = level.getBlockEntity(one) as? GuyWireHookBlockEntity ?: return
        val far = level.getBlockEntity(other) as? GuyWireHookBlockEntity ?: return
        near.wires[other]?.let { near.wire(other, change(it).copy(farFacing = it.farFacing)) }
        far.wires[one]?.let { far.wire(one, change(it).copy(farFacing = it.farFacing)) }
    }

    /** The copper wires drawn from the hook at [at] weathered as copper blocks do, each on its own. */
    fun weatherWires(level: ServerLevel, at: BlockPos, random: RandomSource) {
        val hook = level.getBlockEntity(at) as? GuyWireHookBlockEntity ?: return
        for ((other, wire) in hook.wires) {
            val isDrawnHere = at < other
            if (!isDrawnHere || !wire.canWeather) continue
            val slowdown = if (wire.weather == WeatherState.UNAFFECTED) UNWEATHERED_SLOWDOWN else 1f
            if (random.nextFloat() >= WEATHERING_CHANCE * slowdown) continue
            changeWire(level, at, other) { it.copy(weather = older(it.weather)) }
        }
    }

    /**
     * The hooks the hook at [at] is strung to by wire that carries arc crystal's charge, where their chunks are loaded: a
     * charge crosses such a wire as it crosses a face between two blocks of copper, and whether the hooks themselves carry
     * it is their block tag's to say.
     */
    fun wiredConductorsFrom(level: BlockGetter, at: BlockPos): Collection<BlockPos> {
        if (level.getBlockState(at).block !is GuyWireHookBlock) return emptyList()
        val wires = (level.getBlockEntity(at) as? GuyWireHookBlockEntity)?.wires ?: return emptyList()
        fun isLoaded(other: BlockPos) = (level as? LevelReader)?.hasChunkAt(other) ?: true
        return wires.filter { (other, wire) -> wire.conducts && isLoaded(other) }.keys
    }

    fun older(weather: WeatherState): WeatherState = WeatherState.entries.getOrElse(weather.ordinal + 1) { weather }

    fun younger(weather: WeatherState): WeatherState = WeatherState.entries.getOrElse(weather.ordinal - 1) { weather }

    /** A way across a wire running along [along], for drawing it. */
    fun acrossOf(along: Vec3): Vec3 {
        val isNearlyUpright = abs(along.normalize().y) > NEARLY_UPRIGHT
        return along.cross(if (isNearlyUpright) Direction.EAST.unitVec3 else Direction.UP.unitVec3).normalize()
    }

    /** The block a hook facing [facing] fills, as a fraction of its cell. */
    fun shapeOf(facing: Direction): AABB {
        fun rangeOn(axis: Direction.Axis): Pair<Double, Double> = when {
            axis != facing.axis -> HOOK_FROM to HOOK_TO
            facing.axisDirection == Direction.AxisDirection.POSITIVE -> 0.0 to HOOK_OUT
            else -> SIXTEENTHS - HOOK_OUT to SIXTEENTHS
        }
        val (minX, maxX) = rangeOn(Direction.Axis.X)
        val (minY, maxY) = rangeOn(Direction.Axis.Y)
        val (minZ, maxZ) = rangeOn(Direction.Axis.Z)
        return AABB(minX / SIXTEENTHS, minY / SIXTEENTHS, minZ / SIXTEENTHS, maxX / SIXTEENTHS, maxY / SIXTEENTHS, maxZ / SIXTEENTHS)
    }

    fun message(what: String, vararg about: Any): MutableComponent = Component.translatable("guy_wire.${Locomotion.MOD_ID}.$what", *about)
}

/**
 * One hook's record of a wire: which way the hook at the far end faces, the spool it was strung from and how many it took,
 * and, for the copper spool, how weathered it is and whether it was waxed. Both hooks keep one, each naming the other's facing.
 */
data class GuyWire(
    val farFacing: Direction,
    val spool: Identifier,
    val weather: WeatherState = WeatherState.UNAFFECTED,
    val isWaxed: Boolean = false,
    val spoolsPaid: Int = 1,
) {
    val isCopper: Boolean get() = spool == LocomotionContent.COPPER_WIRE_SPOOL_ID

    /** Whether it carries arc crystal's charge, as bare copper does, waxed or not. */
    val conducts: Boolean get() = isCopper && weather == WeatherState.UNAFFECTED
    val canWeather: Boolean get() = isCopper && !isWaxed && weather != WeatherState.OXIDIZED
}

/** What a hook is made of: iron, or copper weathered to [weather] and perhaps waxed. */
data class HookMetal(val weather: WeatherState?, val isWaxed: Boolean) {
    val isCopper: Boolean get() = weather != null

    companion object {
        val IRON = HookMetal(weather = null, isWaxed = false)
        val COPPER: List<HookMetal> = listOf(false, true).flatMap { isWaxed -> WeatherState.entries.map { HookMetal(it, isWaxed) } }
    }
}

/** A small hook on the face of a block, facing out from it, that guy wires are strung between. */
open class GuyWireHookBlock(properties: Properties, val metal: HookMetal) : Block(properties), EntityBlock {

    init {
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.UP))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING)
    }

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = GuyWireHookBlockEntity(pos, state)

    /** A hook swapped for another, as it weathers or is waxed or scraped, keeps its wires. */
    override fun shouldChangedStateKeepBlockEntity(oldState: BlockState): Boolean = oldState.block is GuyWireHookBlock

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape =
        SHAPES.getValue(state.getValue(FACING))

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? =
        defaultBlockState().setValue(FACING, context.clickedFace).takeIf { it.canSurvive(context.level, context.clickedPos) }

    override fun canSurvive(state: BlockState, level: LevelReader, pos: BlockPos): Boolean =
        GuyWires.canHangOn(level, pos.relative(state.getValue(FACING).opposite))

    /** Falls off with what it hangs on. */
    override fun updateShape(
        state: BlockState,
        level: LevelReader,
        ticks: ScheduledTickAccess,
        pos: BlockPos,
        directionToNeighbour: Direction,
        neighbourPos: BlockPos,
        neighbourState: BlockState,
        random: RandomSource,
    ): BlockState {
        val isWhatItHangsOn = directionToNeighbour == state.getValue(FACING).opposite
        return if (isWhatItHangsOn && !state.canSurvive(level, pos)) Blocks.AIR.defaultBlockState() else state
    }

    /** Ticked to weather its copper wires, whatever the hook is made of. */
    override fun isRandomlyTicking(state: BlockState): Boolean = true

    override fun randomTick(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) {
        GuyWires.weatherWires(level, pos, random)
    }

    /** A spool strings a wire; honeycomb waxes the hook, or else its copper wires; an axe scrapes wax or weathering off either. */
    override fun useItemOn(
        stack: ItemStack,
        state: BlockState,
        level: Level,
        pos: BlockPos,
        player: Player,
        hand: InteractionHand,
        hitResult: BlockHitResult,
    ): InteractionResult = when {
        GuyWires.isASpool(stack) -> GuyWires.useSpoolOn(pos, stack, level, player)
        stack.`is`(Items.HONEYCOMB) -> wax(state, level, pos, player, stack)
        stack.`is`(ItemTags.AXES) -> scrape(state, level, pos, player, stack, hand)
        else -> InteractionResult.TRY_WITH_EMPTY_HAND
    }

    private fun wax(state: BlockState, level: Level, pos: BlockPos, player: Player, honeycomb: ItemStack): InteractionResult {
        val hookCanBeWaxed = metal.isCopper && !metal.isWaxed
        val waxableWires = wiresOf(level, pos).filterValues { it.isCopper && !it.isWaxed }.keys
        if (!hookCanBeWaxed && waxableWires.isEmpty()) return InteractionResult.TRY_WITH_EMPTY_HAND
        if (level.isClientSide) return InteractionResult.SUCCESS
        if (hookCanBeWaxed) {
            changeMetal(state, level, pos, metal.copy(isWaxed = true))
        } else {
            waxableWires.forEach { other -> GuyWires.changeWire(level, pos, other) { it.copy(isWaxed = true) } }
        }
        honeycomb.consume(1, player)
        level.levelEvent(null, LevelEvent.PARTICLES_WAX_ON, pos, 0)
        level.playSound(null, pos, SoundEvents.HONEYCOMB_WAX_ON, SoundSource.BLOCKS, 1.0f, 1.0f)
        return InteractionResult.SUCCESS
    }

    private fun scrape(state: BlockState, level: Level, pos: BlockPos, player: Player, axe: ItemStack, hand: InteractionHand): InteractionResult {
        val wires = wiresOf(level, pos)
        val waxedWires = wires.filterValues { it.isCopper && it.isWaxed }.keys
        val weatheredWires = wires.filterValues { it.isCopper && it.weather != WeatherState.UNAFFECTED }.keys
        val hookWeather = metal.weather
        val isHookWeathered = hookWeather != null && hookWeather != WeatherState.UNAFFECTED
        val isWaxOff = when {
            metal.isWaxed -> true
            isHookWeathered -> false
            waxedWires.isNotEmpty() -> true
            weatheredWires.isNotEmpty() -> false
            else -> return InteractionResult.TRY_WITH_EMPTY_HAND
        }
        if (level.isClientSide) return InteractionResult.SUCCESS
        when {
            metal.isWaxed -> changeMetal(state, level, pos, metal.copy(isWaxed = false))
            hookWeather != null && isHookWeathered -> changeMetal(state, level, pos, metal.copy(weather = GuyWires.younger(hookWeather)))
            waxedWires.isNotEmpty() -> waxedWires.forEach { other -> GuyWires.changeWire(level, pos, other) { it.copy(isWaxed = false) } }
            else -> weatheredWires.forEach { other -> GuyWires.changeWire(level, pos, other) { it.copy(weather = GuyWires.younger(it.weather)) } }
        }
        axe.hurtAndBreak(1, player, hand.asEquipmentSlot())
        level.levelEvent(null, if (isWaxOff) LevelEvent.PARTICLES_WAX_OFF else LevelEvent.PARTICLES_SCRAPE, pos, 0)
        level.playSound(null, pos, (if (isWaxOff) SoundEvents.AXE_WAX_OFF else SoundEvents.AXE_SCRAPE).value(), SoundSource.BLOCKS, 1.0f, 1.0f)
        return InteractionResult.SUCCESS
    }

    private fun wiresOf(level: Level, pos: BlockPos): Map<BlockPos, GuyWire> =
        (level.getBlockEntity(pos) as? GuyWireHookBlockEntity)?.wires.orEmpty()

    private fun changeMetal(state: BlockState, level: Level, pos: BlockPos, to: HookMetal) {
        val block = LocomotionContent.GUY_WIRE_HOOKS[to] ?: return
        level.setBlock(pos, block.withPropertiesOf(state), UPDATE_ALL_IMMEDIATE)
    }

    override fun rotate(state: BlockState, rotation: Rotation): BlockState = state.setValue(FACING, rotation.rotate(state.getValue(FACING)))

    override fun mirror(state: BlockState, mirror: Mirror): BlockState = state.rotate(mirror.getRotation(state.getValue(FACING)))

    companion object {
        val FACING: EnumProperty<Direction> = BlockStateProperties.FACING

        private val SHAPES: Map<Direction, VoxelShape> = Direction.entries.associateWith { facing ->
            val box = GuyWires.shapeOf(facing)
            box(box.minX * 16, box.minY * 16, box.minZ * 16, box.maxX * 16, box.maxY * 16, box.maxZ * 16)
        }
    }
}

/** An unwaxed copper hook, which weathers as copper blocks do, held back by younger copper beside it. */
class WeatheringGuyWireHookBlock(properties: Properties, private val weather: WeatherState) :
    GuyWireHookBlock(properties, HookMetal(weather, isWaxed = false)), WeatheringCopper {

    override fun getAge(): WeatherState = weather

    override fun getNext(state: BlockState): Optional<BlockState> {
        val isOldest = weather == WeatherState.OXIDIZED
        val block = LocomotionContent.GUY_WIRE_HOOKS[HookMetal(GuyWires.older(weather), isWaxed = false)]
        return if (isOldest || block == null) Optional.empty() else Optional.of(block.withPropertiesOf(state))
    }

    override fun randomTick(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) {
        super.randomTick(state, level, pos, random)
        changeOverTime(state, level, pos, random)
    }
}

/** What a hook is strung to: each wire's far hook, and the wire itself, known to both its hooks. */
class GuyWireHookBlockEntity(pos: BlockPos, state: BlockState) : BlockEntity(LocomotionContent.GUY_WIRE_HOOK_ENTITY, pos, state) {

    var wires: Map<BlockPos, GuyWire> = emptyMap()
        private set

    fun wire(other: BlockPos, wire: GuyWire) {
        wires = wires + (other to wire)
        changed()
    }

    fun unwire(other: BlockPos) {
        wires = wires - other
        changed()
    }

    private fun changed() {
        setChanged()
        level?.sendBlockUpdated(blockPos, blockState, blockState, Block.UPDATE_CLIENTS)
    }

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        output.store(WIRES, WIRES_CODEC, wires.map { (to, wire) -> WireEnd(to, wire) })
    }

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        wires = input.read(WIRES, WIRES_CODEC).orElse(emptyList()).associate { it.to to it.wire }
    }

    override fun getUpdatePacket(): Packet<ClientGamePacketListener> = ClientboundBlockEntityDataPacket.create(this)

    override fun getUpdateTag(registries: HolderLookup.Provider): CompoundTag = saveCustomOnly(registries)

    /** Its wires taken down with it, and their spools dropped here. */
    override fun preRemoveSideEffects(pos: BlockPos, state: BlockState) {
        super.preRemoveSideEffects(pos, state)
        val level = level as? ServerLevel ?: return
        val strung = wires
        wires = emptyMap()
        for ((other, wire) in strung) {
            (level.getBlockEntity(other) as? GuyWireHookBlockEntity)?.unwire(pos)
            GuyWires.dropSpools(level, pos, wire)
        }
    }

    private data class WireEnd(val to: BlockPos, val wire: GuyWire)

    private companion object {
        const val WIRES = "wires"

        val WIRE_END_CODEC: Codec<WireEnd> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.fieldOf("to").forGetter { it.to },
                Direction.CODEC.fieldOf("far_facing").forGetter { it.wire.farFacing },
                Identifier.CODEC.fieldOf("spool").forGetter { it.wire.spool },
                WeatherState.CODEC.optionalFieldOf("weather", WeatherState.UNAFFECTED).forGetter { it.wire.weather },
                Codec.BOOL.optionalFieldOf("waxed", false).forGetter { it.wire.isWaxed },
                Codec.INT.optionalFieldOf("spools", 1).forGetter { it.wire.spoolsPaid },
            ).apply(instance) { to, farFacing, spool, weather, isWaxed, spools ->
                WireEnd(to, GuyWire(farFacing, spool, weather, isWaxed, spools))
            }
        }
        val WIRES_CODEC: Codec<List<WireEnd>> = WIRE_END_CODEC.listOf()
    }
}

/** A hook, saying in its tooltip how a wire is strung. */
class GuyWireHookItem(block: Block, properties: Properties) : BlockItem(block, properties) {

    override fun appendHoverText(
        stack: ItemStack,
        context: Item.TooltipContext,
        display: TooltipDisplay,
        lines: Consumer<Component>,
        flag: TooltipFlag,
    ) {
        super.appendHoverText(stack, context, display, lines, flag)
        lines.accept(GuyWires.message("tooltip").withStyle(ChatFormatting.GRAY))
    }
}

/**
 * Our own spools, which let go of a wire begun when used anywhere but on a hook, a block or the air; other mods' coils let go
 * when used on the same hook again.
 */
class GuyWireSpoolItem(properties: Properties) : Item(properties) {

    override fun useOn(context: UseOnContext): InteractionResult = letGoOfAWireBegun(context.itemInHand)

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResult = letGoOfAWireBegun(player.getItemInHand(hand))

    private fun letGoOfAWireBegun(stack: ItemStack): InteractionResult {
        if (!stack.has(LocomotionContent.GUY_WIRE_FROM)) return InteractionResult.PASS
        GuyWires.letGo(stack)
        return InteractionResult.SUCCESS
    }
}
