package co.voik.agesandtheart.content

import co.voik.agesandtheart.platform.Services
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.SectionPos
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.tags.FluidTags
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Arc crystal boots hold their wearer up as the crystal holds itself off every block (Jonah): creative's flight,
 * double-tapped jump and all, at a builder's pace ([HOVER_SPEED]), wherever a solid block lies within [REACH] in any
 * direction, sprinting no faster. A hover holds its height anywhere in that reach and **gains it only over a block within
 * the reach straight below** ([mayRise]), so the boots build a wall and never climb one (Jonah). Supercharged crystal holds them from [SUPERCHARGED_REACH], and spends no charge doing
 * it. In water too deep to wade they give way to swimming ([isAfloat]). Hovering wears the boots by how far they go, as climbing
 * wears [Temperstone]'s, and not at all in one place or where arc crystal is what holds them up. A fall hurts as ever unless
 * they are hovering (Jonah), which `PlayerMixin` sees to.
 *
 * The server grants the flight and takes it back, and tells whoever can see a wearer whether they are hovering; the
 * client warns the wearer near the edge of the reach and draws the signs (`client/ArcHoverLooks`). `PlayerMixin` keeps
 * a sprint from doubling the speed.
 * The flight it granted is marked with [GRANTED], so flight from anything else is never taken away.
 */
object ArcHover {

    /** How far from the wearer a solid block holds them up. */
    const val REACH = 4.0

    /** How far supercharged arc crystal does. */
    const val SUPERCHARGED_REACH = 12.0

    /** How near the edge of the reach the wearer is warned of it. */
    const val WARNS_WITHIN = 1.0

    /** How far short of the reach a rise stops, so that nobody rises out of what holds them up. */
    private const val RISES_SHORT_OF_THE_REACH = 0.25

    /** How fast a hover flies, against creative's 0.05: about a walk, sprinting or not. */
    const val HOVER_SPEED = 0.015f

    /**
     * What holds a wearer up: how far inside the reach they are ([margin], below nothing where they are past it), and
     * the arc crystal holding them up, if any does ([crystal], and whether it is [supercharged]).
     */
    data class Support(val margin: Double, val crystal: BlockPos?, val supercharged: Boolean) {
        val holdsThemUp: Boolean get() = margin > 0.0
    }

    /** One block in reach of the wearer: how far inside its reach they are, and whether it is arc crystal. */
    private data class Hold(val pos: BlockPos, val inside: Double, val isCrystal: Boolean, val supercharged: Boolean)

    fun wornBy(entity: Entity): Boolean =
        entity is LivingEntity && entity.getItemBySlot(EquipmentSlot.FEET).item === AgeContent.ARC_CRYSTAL_BOOTS

    /**
     * What holds [player] up where they are, looking a little past the reach so how far past it they are is known
     * too; null where nothing is near at all.
     */
    fun supportOf(player: Player): Support? {
        val holds = solidNear(player) + superchargedNear(player)
        val nearest = holds.maxByOrNull { it.inside } ?: return null
        val crystal = holds.filter { it.inside > 0.0 && it.isCrystal }.maxByOrNull { it.inside }
        return Support(nearest.inside, crystal?.pos, crystal?.supercharged == true)
    }

    /** Whether a hovering [player] may gain height: a block holding them up lies straight below, with room left to rise in its reach. */
    @JvmStatic
    fun mayRise(player: Player): Boolean {
        val level = player.level()
        val body = player.boundingBox.deflate(BESIDE_THE_FEET, 0.0, BESIDE_THE_FEET)
        val feet = BlockPos.containing(body.minX, body.minY, body.minZ)
        val farCorner = BlockPos.containing(body.maxX, body.minY, body.maxZ)
        return BlockPos.betweenClosed(feet.below(SUPERCHARGED_REACH.toInt() + 1), farCorner).any { pos ->
            val state = level.getBlockState(pos)
            val shape = state.getCollisionShape(level, pos)
            if (shape.isEmpty) return@any false
            val gap = body.minY - (pos.y + shape.max(Direction.Axis.Y))
            val reach = if (isSupercharged(state)) SUPERCHARGED_REACH else REACH
            gap > -ON_THE_GROUND && gap < reach - RISES_SHORT_OF_THE_REACH
        }
    }

    /** The end of a server tick: flight granted to every wearer held up, and taken back from those no longer. */
    fun tick(server: MinecraftServer) {
        for (player in server.playerList.players) hover(player)
    }

    private fun hover(player: ServerPlayer) {
        tellWhetherHovering(player)
        val granted = GRANTED in player.entityTags()
        val flightIsTheirsAnyway = player.isCreative || player.isSpectator
        if (flightIsTheirsAnyway) {
            if (granted) giveBackTheirSpeed(player)
            return
        }
        if (!wornBy(player)) {
            if (granted) takeBack(player)
            return
        }
        if (isAfloat(player)) {
            if (granted) takeBack(player)
            return
        }
        // Allowed to fly and not flying, there is nothing to grant, take back or wear, and no reason to look around.
        if (player.abilities.mayfly && !player.abilities.flying) return
        val support = supportOf(player)
        val isHeld = support?.holdsThemUp == true
        // A little past the reach is left alone, where the client's own reckoning may not have caught up.
        val hasLeftTheReach = support == null || support.margin < -OUT_OF_REACH_TOLERANCE
        when {
            isHeld && !player.abilities.mayfly -> grant(player)
            hasLeftTheReach && granted -> takeBack(player)
        }
        val isWearing = isHeld && support?.crystal == null && player.abilities.flying
        val hovered = player.knownMovement.length()
        if (isWearing && player.random.nextDouble() * Temperstone.BLOCKS_PER_POINT < hovered) {
            player.getItemBySlot(EquipmentSlot.FEET).hurtAndBreak(1, player, EquipmentSlot.FEET)
        }
    }

    private fun grant(player: ServerPlayer) {
        player.abilities.mayfly = true
        player.abilities.flyingSpeed = HOVER_SPEED
        player.addTag(GRANTED)
        player.onUpdateAbilities()
    }

    private fun takeBack(player: ServerPlayer) {
        player.abilities.mayfly = false
        player.abilities.flying = false
        giveBackTheirSpeed(player)
    }

    /** Creative's own flying speed back, and the flight no longer the boots'. */
    private fun giveBackTheirSpeed(player: ServerPlayer) {
        player.abilities.flyingSpeed = CREATIVE_SPEED
        player.removeTag(GRANTED)
        player.onUpdateAbilities()
    }

    /** Whether [player] is in water too deep to wade, where they swim rather than hover. */
    fun isAfloat(player: Player): Boolean =
        player.isEyeInFluid(FluidTags.WATER) || player.getFluidHeight(FluidTags.WATER) > DEEPEST_WADED

    fun isHovering(player: Player): Boolean {
        val flightIsTheirsAnyway = player.isCreative || player.isSpectator
        return !flightIsTheirsAnyway && wornBy(player) && player.abilities.flying
    }

    /** Whether [player] may fly only because the boots let them, and is not flying: a fall then is a fall. */
    fun isFallingInTheBoots(player: Player): Boolean =
        player.abilities.mayfly && !player.abilities.flying && GRANTED in player.entityTags()

    /** Whoever can see [player] told when they begin or stop hovering, so the signs are drawn for everyone. */
    private fun tellWhetherHovering(player: ServerPlayer) {
        val isHovering = isHovering(player)
        val wasHovering = HOVERING in player.entityTags()
        if (isHovering == wasHovering) return
        if (isHovering) player.addTag(HOVERING) else player.removeTag(HOVERING)
        val payload = ArcHoverPayload(player.id, isHovering)
        player.level().chunkSource.chunkMap.getPlayers(player.chunkPosition(), false)
            .filter { it !== player }
            .forEach { Services.NETWORK.sendToPlayer(it, payload) }
    }

    /** [watcher] beginning to see [entity], told it is hovering where it is. */
    fun seen(watcher: ServerPlayer, entity: Entity) {
        val isHovering = entity is Player && HOVERING in entity.entityTags()
        if (isHovering) Services.NETWORK.sendToPlayer(watcher, ArcHoverPayload(entity.id, hovering = true))
    }

    /** Every solid block within the reach of [player], and a little past it. */
    private fun solidNear(player: Player): List<Hold> {
        val level = player.level()
        val body = player.boundingBox
        return blocksAround(body, REACH + LOOKS_PAST_THE_REACH)
            .filter { !level.getBlockState(it).getCollisionShape(level, it).isEmpty }
            .map { pos ->
                val inside = REACH - gapBetween(body, pos)
                val isCrystal = isArcCrystal(level.getBlockState(pos))
                Hold(pos.immutable(), inside, isCrystal, supercharged = false)
            }
            .toList()
    }

    /** Every supercharged crystal within its reach of [player], read only in sections whose palettes may hold one. */
    private fun superchargedNear(player: Player): List<Hold> {
        val level = player.level()
        val body = player.boundingBox
        val reach = SUPERCHARGED_REACH + LOOKS_PAST_THE_REACH
        val lowest = SectionPos.of(BlockPos.containing(body.minX - reach, body.minY - reach, body.minZ - reach))
        val highest = SectionPos.of(BlockPos.containing(body.maxX + reach, body.maxY + reach, body.maxZ + reach))
        fun mayHoldOne(section: SectionPos): Boolean {
            val chunk = level.getChunkSource().getChunkNow(section.x(), section.z()) ?: return false
            val index = level.getSectionIndexFromSectionY(section.y())
            if (index !in chunk.sections.indices) return false
            val blocks = chunk.getSection(index)
            return !blocks.hasOnlyAir() && blocks.maybeHas(::isSupercharged)
        }
        fun superchargedIn(section: SectionPos): Sequence<BlockPos> =
            BlockPos.betweenClosed(section.origin(), section.origin().offset(SECTION_EDGE, SECTION_EDGE, SECTION_EDGE))
                .asSequence()
                .filter { isSupercharged(level.getBlockState(it)) }
                .map { it.immutable() }
        val sections = SectionPos.betweenClosedStream(
            lowest.x(), lowest.y(), lowest.z(), highest.x(), highest.y(), highest.z(),
        ).toList()
        return sections.filter(::mayHoldOne)
            .flatMap { superchargedIn(it).toList() }
            .map { pos ->
                val inside = SUPERCHARGED_REACH - gapBetween(body, pos)
                Hold(pos, inside, isCrystal = true, supercharged = true)
            }
            .filter { it.inside > -LOOKS_PAST_THE_REACH }
    }

    private fun blocksAround(body: AABB, reach: Double): Sequence<BlockPos> = BlockPos.betweenClosed(
        BlockPos.containing(body.minX - reach, body.minY - reach, body.minZ - reach),
        BlockPos.containing(body.maxX + reach, body.maxY + reach, body.maxZ + reach),
    ).asSequence()

    fun isArcCrystal(state: BlockState): Boolean {
        val block = state.block
        return block === AgeContent.ARC_CRYSTAL_CLUSTER ||
            block === AgeContent.CHARGED_ARC_CRYSTAL_CLUSTER ||
            block === AgeContent.ARC_CRYSTAL_BLOCK_BLOCK
    }

    private fun isSupercharged(state: BlockState): Boolean {
        val block = state.block
        val isAChargedBlock = block === AgeContent.ARC_CRYSTAL_BLOCK_BLOCK &&
            state.getValue(ArcCrystalBlock.CHARGE) > ArcCrystalBlock.FLAT
        return block === AgeContent.CHARGED_ARC_CRYSTAL_CLUSTER || isAChargedBlock
    }

    /** How far [body] is from the block at [pos], edge to edge; nothing where they touch. */
    private fun gapBetween(body: AABB, pos: BlockPos): Double {
        val acrossX = max(0.0, max(pos.x - body.maxX, body.minX - (pos.x + 1)))
        val acrossY = max(0.0, max(pos.y - body.maxY, body.minY - (pos.y + 1)))
        val acrossZ = max(0.0, max(pos.z - body.maxZ, body.minZ - (pos.z + 1)))
        return sqrt(acrossX * acrossX + acrossY * acrossY + acrossZ * acrossZ)
    }

    /** The entity tag on a player whose flight these boots granted. */
    private const val GRANTED = "agesandtheart.arc_hover"

    /** The entity tag on a player hovering on these boots, as their watchers were last told. */
    private const val HOVERING = "agesandtheart.arc_hovering"

    /** Vanilla's flying speed for creative. */
    private const val CREATIVE_SPEED = 0.05f

    /** How much of the feet's edges are left out of what lies straight below them, so a wall brushed against is not underfoot. */
    private const val BESIDE_THE_FEET = 0.05

    /** How far into a block's top the feet may read and still stand on it. */
    private const val ON_THE_GROUND = 0.01

    /** The deepest water a wearer hovers from, in blocks: a single block of it, and no more. */
    private const val DEEPEST_WADED = 1.0

    /** How far past the reach the server lets a wearer be before taking the flight back. */
    private const val OUT_OF_REACH_TOLERANCE = 0.5

    /** How far past the reach a wearer's surroundings are read, so how far past it they are is known. */
    private const val LOOKS_PAST_THE_REACH = 1.0

    /** The last block along a section's edge, counted from its first. */
    private const val SECTION_EDGE = 15
}
