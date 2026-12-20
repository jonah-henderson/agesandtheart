package co.voik.agesandtheart.locomotion.body

import co.voik.agesandtheart.locomotion.Locomotion
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.datafix.DataFixTypes
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.world.level.saveddata.SavedDataType
import java.util.Optional

/** The car of line [lineId] standing as blocks, as [squared] puts it. */
data class StandingCar(val lineId: Int, val squared: Squared) {
    companion object {
        /** As saved; what a car's box held besides it, saved once, is read and let go. */
        val CODEC: Codec<StandingCar> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.INT.fieldOf("line").forGetter(StandingCar::lineId),
                Squared.CODEC.fieldOf("squared").forGetter(StandingCar::squared),
                Codec.PASSTHROUGH.optionalFieldOf("held_besides").forGetter { Optional.empty() },
            ).apply(instance) { lineId, squared, _ -> StandingCar(lineId, squared) }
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
