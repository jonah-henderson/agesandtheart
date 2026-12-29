package co.voik.agesandtheart.locomotion.body

import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.RailLines
import co.voik.agesandtheart.locomotion.Tracks
import co.voik.agesandtheart.locomotion.track.BuildingSide
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import com.mojang.serialization.Codec
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.datafix.DataFixTypes
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.world.level.saveddata.SavedDataType

/**
 * Every stop plate laid in a level, those of cars standing as blocks among them, kept so that a car sent to a dock lines up
 * with its platform's plates though nobody is near.
 */
class PlatformPlates private constructor(saved: List<BlockPos>) : SavedData() {
    private val laid: MutableSet<BlockPos> = saved.toMutableSet()

    fun learnOf(plate: BlockPos) {
        if (laid.add(plate.immutable())) setDirty()
    }

    fun forget(plate: BlockPos) {
        if (laid.remove(plate)) setDirty()
    }

    /** The plates of the platform at [dock]. */
    fun at(dock: BlockPos, level: ServerLevel): List<BlockPos> {
        if (laid.isEmpty()) return emptyList()
        val lines = RailLines.of(level)
        val standing by lazy {
            StandingCars.of(level).all.mapNotNull { car -> lines[car.lineId]?.let { car.squared to lines.bodyOf(it, level) } }
        }
        return ofThePlatform(dock, laid, Tracks.of(level).network) { plate -> standing.any { (squared, body) -> isACars(plate, squared, body) } }
    }

    companion object {
        private val CODEC: Codec<PlatformPlates> =
            BlockPos.CODEC.listOf().fieldOf("plates").codec().xmap(::PlatformPlates) { it.laid.toList() }

        private val TYPE: SavedDataType<PlatformPlates> =
            SavedDataType(Locomotion.id("platform_plates"), { PlatformPlates(emptyList()) }, CODEC, DataFixTypes.LEVEL)

        fun of(level: ServerLevel): PlatformPlates = level.dataStorage.computeIfAbsent(TYPE)

        /** Those of [plates] that are the platform's at [dock]: within its reach, nearer no other dock, and none that [isACars]. */
        fun ofThePlatform(dock: BlockPos, plates: Collection<BlockPos>, network: TrackNetwork, isACars: (BlockPos) -> Boolean): List<BlockPos> {
            if (!network.isADock(dock)) return emptyList()
            val reach = BuildingSide.reachAbout(dock)
            fun isNearerAnother(plate: BlockPos): Boolean {
                val fromHere = plate.distSqr(dock)
                return network.stops.keys.any { it.distSqr(plate) < fromHere }
            }
            return plates.filter { reach.isInside(it) && !isNearerAnother(it) && !isACars(it) }
        }

        /** Whether a car whose plates are [cars] stands with its foremost level along [along] with the foremost of [platform], coming one way or the other. */
        fun linesUp(cars: Collection<BlockPos>, platform: Collection<BlockPos>, along: Direction.Axis): Boolean {
            if (cars.isEmpty() || platform.isEmpty()) return false
            fun at(plate: BlockPos) = plate.get(along)
            return cars.maxOf(::at) == platform.maxOf(::at) || cars.minOf(::at) == platform.minOf(::at)
        }

        /** Whether the plate at [plate] is part of the car built of [body], standing as [squared] puts it, or lies on it. */
        fun isACars(plate: BlockPos, squared: Squared, body: CarBody): Boolean =
            squared.cellOf(plate) in body.blocks || squared.cellOf(plate.below()) in body.blocks
    }
}
