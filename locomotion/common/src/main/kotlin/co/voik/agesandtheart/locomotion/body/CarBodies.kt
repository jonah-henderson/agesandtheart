package co.voik.agesandtheart.locomotion.body

import co.voik.agesandtheart.locomotion.Locomotion
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.datafix.DataFixTypes
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.world.level.saveddata.SavedDataType

/**
 * Every car's body in a level, apart from its line, by number: saved only when one is added or let go, since a body never
 * changes, rather than with every move of its car.
 */
class CarBodies private constructor(saved: Map<Int, CarBody>, lastGiven: Int) : SavedData() {
    private val byId: MutableMap<Int, CarBody> = saved.toMutableMap()

    /** The last number given to a body. None is given twice, since clients keep the bodies they were sent by number. */
    private var lastGiven: Int = maxOf(lastGiven, saved.keys.maxOrNull() ?: 0)

    operator fun get(id: Int): CarBody? = byId[id]

    /** Keeps [body], and says its number. */
    fun add(body: CarBody): Int {
        lastGiven++
        byId[lastGiven] = body
        setDirty()
        return lastGiven
    }

    /** Lets go of every body but those numbered in [kept]. */
    fun keepOnly(kept: Set<Int>) {
        if (byId.keys.retainAll(kept)) setDirty()
    }

    private class Numbered(val id: Int, val body: CarBody)

    companion object {
        private val NUMBERED: Codec<Numbered> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.INT.fieldOf("id").forGetter(Numbered::id),
                CarBody.CODEC.fieldOf("body").forGetter(Numbered::body),
            ).apply(instance, ::Numbered)
        }

        private val CODEC: Codec<CarBodies> = RecordCodecBuilder.create { instance ->
            instance.group(
                NUMBERED.listOf().fieldOf("bodies").forGetter { bodies -> bodies.byId.map { (id, body) -> Numbered(id, body) } },
                Codec.INT.optionalFieldOf("last_given", 0).forGetter(CarBodies::lastGiven),
            ).apply(instance) { numbered, lastGiven -> CarBodies(numbered.associate { it.id to it.body }, lastGiven) }
        }

        private val TYPE: SavedDataType<CarBodies> =
            SavedDataType(Locomotion.id("car_bodies"), { CarBodies(emptyMap(), lastGiven = 0) }, CODEC, DataFixTypes.LEVEL)

        fun of(level: ServerLevel): CarBodies = level.dataStorage.computeIfAbsent(TYPE)
    }
}
