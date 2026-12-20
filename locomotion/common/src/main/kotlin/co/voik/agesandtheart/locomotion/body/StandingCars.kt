package co.voik.agesandtheart.locomotion.body

import co.voik.agesandtheart.locomotion.Locomotion
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.datafix.DataFixTypes
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.world.level.saveddata.SavedDataType

/** The car of line [lineId] standing as blocks, as [squared] puts it; and what else its box held as it was set down, block by block. */
data class StandingCar(val lineId: Int, val squared: Squared, val heldBesides: Map<BlockPos, BlockState>) {
    companion object {
        private data class Held(val at: BlockPos, val state: BlockState)

        private val HELD_CODEC: Codec<Held> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.fieldOf("at").forGetter(Held::at),
                BlockState.CODEC.fieldOf("state").forGetter(Held::state),
            ).apply(instance, ::Held)
        }

        val CODEC: Codec<StandingCar> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.INT.fieldOf("line").forGetter(StandingCar::lineId),
                Squared.CODEC.fieldOf("squared").forGetter(StandingCar::squared),
                HELD_CODEC.listOf().fieldOf("held_besides").forGetter { car -> car.heldBesides.map { (at, state) -> Held(at, state) } },
            ).apply(instance) { lineId, squared, held -> StandingCar(lineId, squared, held.associate { it.at to it.state }) }
        }
    }
}

/** The cars standing as blocks in a level, by line. */
class StandingCars private constructor(saved: List<StandingCar>) : SavedData() {
    private val byLine: MutableMap<Int, StandingCar> = saved.associateByTo(LinkedHashMap(), StandingCar::lineId)

    val all: List<StandingCar> get() = byLine.values.toList()

    operator fun get(lineId: Int): StandingCar? = byLine[lineId]

    fun keep(car: StandingCar) {
        byLine[car.lineId] = car
        setDirty()
    }

    fun forget(lineId: Int) {
        if (byLine.remove(lineId) != null) setDirty()
    }

    companion object {
        private val CODEC: Codec<StandingCars> =
            StandingCar.CODEC.listOf().fieldOf("cars").codec().xmap(::StandingCars, StandingCars::all)

        private val TYPE: SavedDataType<StandingCars> =
            SavedDataType(Locomotion.id("standing_cars"), { StandingCars(emptyList()) }, CODEC, DataFixTypes.LEVEL)

        fun of(level: ServerLevel): StandingCars = level.dataStorage.computeIfAbsent(TYPE)
    }
}
