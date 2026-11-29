package co.voik.agesandtheart.book

import co.voik.agesandtheart.station.MachineNeed
import co.voik.agesandtheart.station.NeedMet
import co.voik.agesandtheart.station.NeedReadings
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.ContainerData
import net.minecraft.world.inventory.SimpleContainerData
import net.minecraft.world.item.ItemStack

/** A book lift's screen, opened from the frame running it: how each of its needs stands, and nothing to hold. */
class BookLiftMenu(
    containerId: Int,
    private val needReadings: ContainerData,
    private val stillValidFor: (Player) -> Boolean,
) : AbstractContainerMenu(BookLifts.MENU, containerId) {

    /** The client's, which vanilla's data syncing fills in. */
    constructor(containerId: Int) : this(containerId, SimpleContainerData(MachineNeed.entries.size), { true })

    init {
        addDataSlots(needReadings)
    }

    /** The lift's needs, and how each stands. */
    val needs: List<Pair<MachineNeed, NeedMet>> get() = NeedReadings.readFrom(needReadings)

    override fun quickMoveStack(player: Player, index: Int): ItemStack = ItemStack.EMPTY

    override fun stillValid(player: Player): Boolean = stillValidFor(player)

    companion object {
        /** What a book lift needs. */
        val NEEDS: List<MachineNeed> = listOf(MachineNeed.POWER)
    }
}
