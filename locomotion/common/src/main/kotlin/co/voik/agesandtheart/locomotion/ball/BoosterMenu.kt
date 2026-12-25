package co.voik.agesandtheart.locomotion.ball

import co.voik.agesandtheart.locomotion.LocomotionContent
import co.voik.agesandtheart.locomotion.Tracks
import co.voik.agesandtheart.locomotion.track.BoosterStrength
import co.voik.agesandtheart.station.MachineNeed
import co.voik.agesandtheart.station.NeedMet
import co.voik.agesandtheart.station.NeedReadings
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.ContainerData
import net.minecraft.world.inventory.SimpleContainerData
import net.minecraft.world.item.ItemStack

/** The booster in [cell], as its screen sets it: its strength is kept with the track, and arc crystal lets that go past full. */
class BoosterControls(private val level: ServerLevel, private val cell: BlockPos) {

    /** The strength it is set to, or [BoosterMenu.OFF_THE_TRACK] where its span is gone. */
    val percent: Int get() = Tracks.of(level).network.boosters[cell]?.strength?.percent ?: BoosterMenu.OFF_THE_TRACK

    /** How its power stands. The redstone it runs on is no near miss for crystal. */
    val power: NeedMet get() = MachineNeed.POWER.howMetAround(level, listOf(cell)).takeIf { it.isMet } ?: NeedMet.MISSING

    val isStillThere: Boolean get() = level.getBlockState(cell).block is BoosterBlock

    fun setPercent(percent: Int) = set(setOf(cell), percent)

    /** How many other boosters are connected to it. */
    val connected: Int get() = (Tracks.of(level).network.boostersConnectedTo(cell).size - 1).coerceAtLeast(0)

    /** Sets every booster connected to this one as this is, or as near as each may go. */
    fun applyToAllConnected() {
        val percent = percent.takeIf { it != BoosterMenu.OFF_THE_TRACK } ?: return
        set(Tracks.of(level).network.boostersConnectedTo(cell), percent)
    }

    /** Lowers it to what the crystal still beside it allows, and looks again later while it is set past full. */
    fun lowerToWhatIsAllowed() {
        if (percent > BoosterStrength.FULL) setPercent(percent)
    }

    private fun set(cells: Set<BlockPos>, percent: Int) {
        val allowed = cells.associateWith { percent.coerceIn(0, strongestAt(it, percent)) }
        Tracks.of(level).setBoosterStrengths(allowed, level)
        for ((at, set) in allowed) {
            val block = LocomotionContent.BOOSTER_BLOCK
            val isToBeLookedAt = set > BoosterStrength.FULL && !level.blockTicks.hasScheduledTick(at, block)
            if (isToBeLookedAt) level.scheduleTick(at, block, LOOKED_AT_EVERY)
        }
    }

    /** The most the booster at [at] may be set to, looked for only where [wanted] is past full. */
    private fun strongestAt(at: BlockPos, wanted: Int): Int {
        val needsCrystal = wanted > BoosterStrength.FULL
        return if (needsCrystal && level.isLoaded(at)) BoosterMenu.strongestWith(BoosterControls(level, at).power) else BoosterStrength.FULL
    }

    private companion object {
        /** How often one set past full looks for its crystal, in ticks: what is wired to it by copper goes without telling it. */
        const val LOOKED_AT_EVERY = 20
    }
}

/**
 * A booster's screen: how its power stands, and its strength, which is set by pressing the menu button numbered as the
 * percentage.
 */
class BoosterMenu private constructor(
    containerId: Int,
    private val readings: ContainerData,
    private val needReadings: ContainerData,
    private val booster: BoosterControls?,
    private val stillValidFor: (Player) -> Boolean,
) : AbstractContainerMenu(LocomotionContent.BOOSTER_MENU, containerId) {

    constructor(containerId: Int, booster: BoosterControls, cell: BlockPos) : this(
        containerId,
        ReadingsOf(booster),
        NeedReadings { need -> if (need == MachineNeed.POWER) booster.power else null },
        booster,
        { player -> booster.isStillThere && player.isWithinBlockInteractionRange(cell, REACH_TO_SPARE) },
    )

    /** The client's, which vanilla's syncing fills in. */
    constructor(containerId: Int) : this(containerId, SimpleContainerData(READINGS), SimpleContainerData(MachineNeed.entries.size), null, { true })

    init {
        addDataSlots(readings)
        addDataSlots(needReadings)
    }

    val percent: Int get() = readings.get(STRENGTH_READING)

    /** How many other boosters are connected to it. */
    val connected: Int get() = readings.get(CONNECTED_READING)

    val needs: List<Pair<MachineNeed, NeedMet>> get() = NeedReadings.readFrom(needReadings)

    /** The most it may be set to, with the crystal powering it. */
    val strongest: Int get() = strongestWith(needs.firstOrNull { (need, _) -> need == MachineNeed.POWER }?.second ?: NeedMet.MISSING)

    override fun clickMenuButton(player: Player, id: Int): Boolean {
        val booster = booster ?: return false
        when (id) {
            APPLY_TO_ALL -> booster.applyToAllConnected()
            in 0..BoosterStrength.WITH_SUPERCHARGED_CRYSTAL -> booster.setPercent(id)
            else -> return false
        }
        return true
    }

    override fun quickMoveStack(player: Player, index: Int): ItemStack = ItemStack.EMPTY

    override fun stillValid(player: Player): Boolean = stillValidFor(player)

    private class ReadingsOf(private val booster: BoosterControls) : ContainerData {
        override fun get(index: Int): Int = if (index == STRENGTH_READING) booster.percent else booster.connected

        override fun set(index: Int, value: Int) = Unit

        override fun getCount(): Int = READINGS
    }

    companion object {
        private const val STRENGTH_READING = 0
        private const val CONNECTED_READING = 1
        private const val READINGS = 2

        /** The strength of a booster whose span is gone, which cannot be set. */
        const val OFF_THE_TRACK = -1

        /** The menu button that sets every connected booster alike, past those that set a strength. */
        const val APPLY_TO_ALL = BoosterStrength.WITH_SUPERCHARGED_CRYSTAL + 1

        /** How far past a player's reach the screen stays open, as vanilla's do. */
        private const val REACH_TO_SPARE = 4.0

        fun strongestWith(power: NeedMet): Int = when (power) {
            NeedMet.MISSING, NeedMet.WRONGLY -> BoosterStrength.FULL
            NeedMet.MET -> BoosterStrength.WITH_CRYSTAL
            NeedMet.SUPERCHARGED -> BoosterStrength.WITH_SUPERCHARGED_CRYSTAL
        }
    }
}
