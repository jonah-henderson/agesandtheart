package co.voik.agesandtheart.content

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.RandomSource
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.LightLayer
import net.minecraft.world.level.ScheduledTickAccess
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.SegmentableBlock
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.level.block.state.properties.IntegerProperty
import net.minecraft.world.level.material.FluidState
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.VoxelShape

/**
 * The algae the D'ni lived on: a red mat lying in the top of still, sunless water, glowing (design §7.6).
 *
 * **It is the water it floats in.** The block occupies the topmost water block rather than standing on it,
 * so [getFluidState] answers with a source and the lake reads as unbroken — a mat sitting in the block
 * above would leave a seam of air between the growth and the water it lives on.
 *
 * **Sunlight kills it, torchlight does not.** The rule is keyed on the *sky* channel alone, which is what
 * makes it a cavern plant rather than a dark-cave one: a D'ni city may be lit as brightly as its builders
 * like and the crop is untouched, and no amount of roofing over an open pond will grow it.
 *
 * **And it keeps the hour.** A mat is burning or it is out — [LIT], a state the light engine can read,
 * where the clock is not — and the world's own day decides which: alight from sunrise, dark from sunset.
 * **What you see and what you see by are separate**: the model is drawn full-bright at every hour, so a
 * night lake reads as red specks in a black cavern, while the light it *casts* is all or nothing.
 *
 * **The fade is the lake's, never a mat's.** No mat is ever half lit; what crosses gradually is which
 * mats have woken to the hour, so a lake turns in patches. That is also the whole of what it costs — two
 * light changes a day apiece rather than the twenty-eight a ladder of rungs needed, which on a vault's
 * lake is the difference between a relight and a storm of them.
 *
 * **And a mat that turns turns the ones around it**, a ripple across the lake — see [turnToTheHour].
 *
 * **A quarter at a time**, as vanilla's leaf litter lies: one to four segments a block, each facing its own way,
 * sown, grown and harvested a quarter at a time. The default is a whole mat, which is what every mat lying in a
 * world from before the quarters reads as.
 */
class AlgaeBlock(properties: BlockBehaviour.Properties) : Block(properties), SegmentableBlock {

    init {
        registerDefaultState(stateDefinition.any().setValue(LIT, true).setValue(FACING, Direction.NORTH).setValue(AMOUNT, WHOLE))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(LIT, FACING, AMOUNT)
    }

    /**
     * A quarter more on a mat already there, or a first quarter facing the sower, sown at whatever the hour is so it
     * matches the lake it was planted in.
     */
    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? {
        val standing = context.level.getBlockState(context.clickedPos)
        if (standing.`is`(this)) return standing.setValue(AMOUNT, minOf(WHOLE, standing.getValue(AMOUNT) + 1))
        return defaultBlockState()
            .setValue(FACING, context.horizontalDirection.opposite)
            .setValue(AMOUNT, A_QUARTER)
            .setValue(LIT, isLitAtHour(context.level.defaultClockTime))
    }

    override fun canBeReplaced(state: BlockState, context: BlockPlaceContext): Boolean =
        canBeReplaced(state, context, AMOUNT) || super<Block>.canBeReplaced(state, context)

    override fun rotate(state: BlockState, rotation: Rotation): BlockState =
        state.setValue(FACING, rotation.rotate(state.getValue(FACING)))

    override fun mirror(state: BlockState, mirror: Mirror): BlockState = rotate(state, mirror.getRotation(state.getValue(FACING)))

    /** The water it lies in, so the surface is unbroken and anything swimming through carries on. */
    override fun getFluidState(state: BlockState): FluidState = Fluids.WATER.getSource(false)

    override fun getShape(
        state: BlockState,
        level: BlockGetter,
        pos: BlockPos,
        context: CollisionContext,
    ): VoxelShape = MAT

    override fun canSurvive(state: BlockState, level: LevelReader, pos: BlockPos): Boolean =
        canGrowAt(level, pos)

    /**
     * **Washed away the moment it stops being the surface of still water**, and back into the water it was
     * lying in rather than into air, so a lake keeps its face where a mat goes.
     *
     * Declaring [canSurvive] alone bought nothing: it is only ever asked through this, which is where a
     * plant answers a neighbour changing, and without it the mat survived anything at all happening around
     * it — lava ran across a lake and simply capped the growth, which is what a walk found (2026-09-08).
     * Fluid running over it is now the ordinary case: the mat dissolves, and the lava meets water rather
     * than algae.
     */
    override fun updateShape(
        state: BlockState,
        level: LevelReader,
        ticks: ScheduledTickAccess,
        pos: BlockPos,
        direction: Direction,
        neighbourPos: BlockPos,
        neighbourState: BlockState,
        random: RandomSource,
    ): BlockState =
        if (canSurvive(state, level, pos)) state
        else Blocks.WATER.defaultBlockState()

    /**
     * Wither in the sun, and otherwise fill out a quarter at a time, and a whole mat spread across the water.
     *
     * **The spread is a mushroom's**, which is the shape that fills a place and then stops: a crowded
     * neighbourhood simply declines, so a lake comes out mottled rather than paved and clearing a patch
     * lets the ones around it close the gap. Nothing here reaches for a position the plant could not have
     * been placed at, so it can only ever follow the surface of the water it is already on.
     */
    override fun randomTick(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) {
        if (level.getBrightness(LightLayer.SKY, pos) > NO_SUN_AT_ALL) {
            level.setBlockAndUpdate(pos, Blocks.WATER.defaultBlockState())
            return
        }
        // **The hour is followed and the tick carries on**, rather than being spent on it: returning here
        // would skip the spread on the ticks that happen to fall at dawn or dusk.
        turnToTheHour(state, level, pos, random)
        val lit = isLitAtHour(level.defaultClockTime)
        if (random.nextInt(SPREADS_ONE_TICK_IN) != 0) return
        val quarters = state.getValue(AMOUNT)
        if (quarters < WHOLE) {
            level.setBlockAndUpdate(pos, level.getBlockState(pos).setValue(AMOUNT, quarters + 1))
            return
        }
        if (crowdedAround(level, pos)) return
        val reachX = random.nextInt(SPREAD_ACROSS * 2 + 1) - SPREAD_ACROSS
        val reachY = random.nextInt(SPREAD_DOWN * 2 + 1) - SPREAD_DOWN
        val reachZ = random.nextInt(SPREAD_ACROSS * 2 + 1) - SPREAD_ACROSS
        val to = pos.offset(reachX, reachY, reachZ)
        if (!level.getBlockState(to).`is`(Blocks.WATER)) return
        if (!canGrowAt(level, to)) return
        // **At the hour, not at the default**, which is lit. A mat sown into a dark lake would otherwise
        // come up burning and stay that way until its own random tick found it a minute later — and one
        // mat lights a wide circle of water, so what that reads as is a patch of the lake turning *on* at
        // midnight (Jonah, walked 2026-09-08).
        val sown = defaultBlockState().setValue(LIT, lit).setValue(AMOUNT, A_QUARTER)
        level.setBlockAndUpdate(to, sown.setValue(FACING, Direction.Plane.HORIZONTAL.getRandomDirection(random)))
    }

    /** A ripple arriving — see [turnToTheHour]. */
    override fun tick(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) {
        turnToTheHour(state, level, pos, random)
    }

    /**
     * A mat out of step with the hour turned to it, **and the turn rippling out across the lake** — vanilla's
     * eyeblossom, whose patches open and close the same way.
     *
     * Every mat within reach still at the old hour is scheduled to turn after a delay that grows with its
     * distance, and turns its own neighbours in turn, so one random tick sends a wave through the whole
     * mat. That is what turns a lake at one speed both ways, where a random-tick process alone waits on its
     * last straggler; and a chunk come back after the hour turned needs nothing of its own, since the
     * first of its mats to tick sets the wave going.
     */
    private fun turnToTheHour(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) {
        val lit = isLitAtHour(level.defaultClockTime)
        if (state.getValue(LIT) == lit) return
        level.setBlock(pos, state.setValue(LIT, lit), UPDATE_CLIENTS)
        for (around in BlockPos.betweenClosed(
            pos.offset(-RIPPLES_ACROSS, -RIPPLES_UP_AND_DOWN, -RIPPLES_ACROSS),
            pos.offset(RIPPLES_ACROSS, RIPPLES_UP_AND_DOWN, RIPPLES_ACROSS),
        )) {
            // Any mat still at the old hour, whatever its quarters or the way they face.
            val stillAtTheOldHour = level.getBlockState(around).let { it.`is`(this) && it.getValue(LIT) == state.getValue(LIT) }
            if (!stillAtTheOldHour) continue
            val distance = Math.sqrt(pos.distSqr(around))
            level.scheduleTick(around.immutable(), this, rippleDelay(distance, random))
        }
    }

    /** Whether this neighbourhood already holds as much as it will hold — see [MOST_IN_REACH]. */
    private fun crowdedAround(level: ServerLevel, pos: BlockPos): Boolean {
        var found = 0
        for (around in BlockPos.betweenClosed(
            pos.offset(-SPREAD_ACROSS, -SPREAD_DOWN, -SPREAD_ACROSS),
            pos.offset(SPREAD_ACROSS, SPREAD_DOWN, SPREAD_ACROSS),
        )) {
            if (!level.getBlockState(around).`is`(this)) continue
            found++
            if (found >= MOST_IN_REACH) return true
        }
        return false
    }

    companion object {

        /**
         * Whether a mat can lie here — **the same three facts the feature places on and the D'ni city
         * looks for**: still water, nothing over its face, and no sun on it.
         *
         * The feature cannot ask this one: the light engine has not run when decoration does, so it reads
         * the heightmap for the same fact instead (see `Algae`). Everything else is shared.
         */
        fun canGrowAt(level: LevelReader, pos: BlockPos): Boolean {
            val standsOnSomething = !level.getBlockState(pos.below()).isAir
            val isTheSurface = level.getFluidState(pos.above()).isEmpty
            val noSunReachesIt = level.getBrightness(LightLayer.SKY, pos) <= NO_SUN_AT_ALL
            return standsOnSomething && isTheSurface && noSunReachesIt
        }

        /**
         * How bright the sky channel may be over it. **Zero, not a threshold**: the plant is meant to be
         * impossible under the open sky rather than merely unhappy there, and any level above nothing at
         * all means the sun reaches it at some hour.
         */
        const val NO_SUN_AT_ALL = 0

        /**
         * Whether a mat is burning — **a state rather than a brightness**, because `lightLevel` is asked
         * of the block state and can never be asked of the clock.
         */
        val LIT: BooleanProperty = BooleanProperty.create("lit")

        /** Which way a mat's first quarter faces; the rest follow it round, as leaf litter's do. */
        val FACING: EnumProperty<Direction> = BlockStateProperties.HORIZONTAL_FACING

        /** How many quarters of the block the mat covers. */
        val AMOUNT: IntegerProperty = SegmentableBlock.AMOUNT

        const val A_QUARTER = SegmentableBlock.MIN_SEGMENT
        const val WHOLE = SegmentableBlock.MAX_SEGMENT

        /**
         * What a mat emits: everything or nothing.
         *
         * **Nothing is the load-bearing half**, and it is what makes this a night: the roofed dimension
         * type admits monsters at block light zero, so a floor of even one would keep every hostile thing
         * off the lake for ever, where going properly dark makes the cavern a different place after dusk.
         */
        fun lightAt(state: BlockState): Int = if (state.getValue(LIT)) BRIGHTEST else OUT

        /**
         * Whether the hour at [clockTime] is one the algae burns at — **the world's own day, kept by a
         * plant that cannot see it**: alight at sunrise, out at sunset, and nothing in between to be
         * halfway through.
         *
         * A ladder of rungs stood here and read the hour as a curve. It cost every mat twenty-eight light
         * changes a day, and it bought nothing a walk could see: the lake's fade was always the scatter of
         * the random ticks rather than the shape of the curve, and near midnight a mat that had not ticked
         * since the evening still carried a rung or two, so the lake came out speckled with lights when it
         * should have been black.
         *
         * **The dimension's own clock** (`Level.getDefaultClockTime`), which is what 26.1 replaced
         * `getDayTime` with: a world declares which clock it runs on, and a sealed Age with no sun still
         * runs on one. That is the whole trick — the algae is how a people with no sky read the hour.
         */
        fun isLitAtHour(clockTime: Long): Boolean = Math.floorMod(clockTime, A_DAY) < NIGHT_FALLS

        /** How long a ripple takes to reach a mat [distance] blocks away, in ticks: the eyeblossom's. */
        fun rippleDelay(distance: Double, random: RandomSource): Int {
            val soonest = (distance * FASTEST_TICKS_A_BLOCK).toInt()
            val latest = (distance * SLOWEST_TICKS_A_BLOCK).toInt()
            return random.nextIntBetweenInclusive(soonest, latest)
        }

        /**
         * The top rung, and so how many there are — **cave vines' own**, which is what the lake being the
         * light of the world asks for. One below what a block can emit, deliberately: full brightness is
         * glowstone's, and a growth should not be the brightest thing there is.
         */
        const val BRIGHTEST = 14

        /** And what it emits when it is not — see [lightAt] for why nothing is the number that matters. */
        const val OUT = 0

        private const val A_DAY = 24000L

        /** Vanilla's own sunset, and zero is its sunrise — so "dark from sundown to sunup" is literal. */
        private const val NIGHT_FALLS = 12000L

        /** How far a turning mat reaches, across and up and down — the eyeblossom's. See [turnToTheHour]. */
        private const val RIPPLES_ACROSS = 3
        private const val RIPPLES_UP_AND_DOWN = 2

        /** How many ticks a ripple takes to cross a block, at its quickest and its slowest. */
        private const val FASTEST_TICKS_A_BLOCK = 5
        private const val SLOWEST_TICKS_A_BLOCK = 10

        /** How thin it lies in its block — enough to read as a growth on the water and not as a lid. */
        private val MAT: VoxelShape = box(0.0, 0.0, 0.0, 16.0, 1.0, 16.0)

        /** How often a mat considers spreading at all, against a random tick. Vanilla's mushroom rate. */
        private const val SPREADS_ONE_TICK_IN = 25

        /** How far a spread reaches, and how much of a step down it will take to follow a falling shore. */
        private const val SPREAD_ACROSS = 4
        private const val SPREAD_DOWN = 1

        /**
         * How many mats in that reach are enough. **A quarter of the surface it can see**, so a lake comes
         * out mottled with open water between the patches rather than paved over — read against the 81
         * columns [SPREAD_ACROSS] spans.
         */
        private const val MOST_IN_REACH = 20
    }
}
