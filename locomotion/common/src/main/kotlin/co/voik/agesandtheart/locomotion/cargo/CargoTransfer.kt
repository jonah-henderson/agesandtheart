package co.voik.agesandtheart.locomotion.cargo

import co.voik.agesandtheart.locomotion.RailLines
import co.voik.agesandtheart.locomotion.body.StandingCars
import co.voik.agesandtheart.platform.Services
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack

/**
 * Moving items between storage blocks through each loader's item transfer, so that any mod's storage is reached as a chest is.
 * A storage is asked for whole, ignoring the sides a furnace or the like keeps apart.
 */
interface CargoStorage {
    /** Whether the block at [position] holds items that can be moved in or out. */
    fun holdsItems(level: ServerLevel, position: BlockPos): Boolean

    /** Whether the storage at [position] holds any items. */
    fun hasItemsIn(level: ServerLevel, position: BlockPos): Boolean

    /** Moves up to [most] items that [allows] lets through from the storage at [from] into the one at [into]; how many moved. */
    fun move(level: ServerLevel, from: BlockPos, into: BlockPos, allows: (ItemStack) -> Boolean, most: Int): Int
}

/**
 * Where a car stands as blocks at a station its cargo port works at, and that port touches one that is not the car's, the
 * dock's port works on every storage of the car, by its own rules where it has them and the car port's where it leaves a gap,
 * a pass every half second, up to a stack each way.
 */
object CargoTransfer {
    val STORAGE: CargoStorage by lazy { Services.load(CargoStorage::class.java) }

    private const val TICKS_BETWEEN_PASSES = 10L
    private const val MOST_EACH_WAY = 64

    fun tick(level: ServerLevel) {
        if (level.gameTime % TICKS_BETWEEN_PASSES != 0L) return
        val lines = RailLines.of(level)
        for (standing in StandingCars.of(level).all) {
            val line = lines[standing.lineId] ?: continue
            val cells = lines.bodyOf(line, level).blocks.keys.map(standing.squared::worldOf).toSet()
            if (cells.none(level::isLoaded)) continue
            val station = lines.dockStoodAt(line, level)
            val pairs = portsMeeting(cells, station, level)
            if (pairs.isEmpty()) continue
            val storages = cells.filter { level.isLoaded(it) && level.getBlockEntity(it) != null && STORAGE.holdsItems(level, it) }
            for ((dockPort, carPort) in pairs) work(dockPort, dockPort.rules.filledFrom(carPort.rules), storages, level)
        }
    }

    /**
     * Each cargo port outside [cells] touching one inside them that works at [station], with the first such car port it
     * touches.
     */
    private fun portsMeeting(cells: Set<BlockPos>, station: BlockPos?, level: ServerLevel): Map<CargoPortBlockEntity, CargoPortBlockEntity> {
        fun portAt(position: BlockPos) = if (level.isLoaded(position)) level.getBlockEntity(position) as? CargoPortBlockEntity else null
        fun worksHere(port: CargoPortBlockEntity) = station == null || port.worksAt(station)
        val carPorts = cells.mapNotNull(::portAt).filter(::worksHere)
        val meeting = LinkedHashMap<CargoPortBlockEntity, CargoPortBlockEntity>()
        for (carPort in carPorts) {
            val touching = Direction.entries.map(carPort.blockPos::relative).filter { it !in cells }.mapNotNull(::portAt)
            for (dockPort in touching) meeting.putIfAbsent(dockPort, carPort)
        }
        return meeting
    }

    /**
     * [rules] worked through [dockPort] on [storages]: unloading first, then loading what the load filter allows and, where
     * both are done, the unload filter would not take straight back.
     */
    private fun work(dockPort: CargoPortBlockEntity, rules: CargoRules, storages: List<BlockPos>, level: ServerLevel) {
        val mode = rules.mode
        val unloadFilter = rules.unloadFilter
        val loadFilter = rules.loadFilter
        if (mode.unloads) moveUpTo(MOST_EACH_WAY, storages) { storage, room -> STORAGE.move(level, storage, dockPort.blockPos, unloadFilter::allows, room) }
        if (mode.loads) {
            fun mayLoad(stack: ItemStack): Boolean {
                val wouldComeStraightBack = mode.unloads && unloadFilter.allows(stack)
                return loadFilter.allows(stack) && !wouldComeStraightBack
            }
            moveUpTo(MOST_EACH_WAY, storages) { storage, room -> STORAGE.move(level, dockPort.blockPos, storage, ::mayLoad, room) }
        }
    }

    private fun moveUpTo(most: Int, storages: List<BlockPos>, moveWith: (BlockPos, Int) -> Int) {
        var left = most
        for (storage in storages) {
            if (left <= 0) return
            left -= moveWith(storage, left)
        }
    }
}
