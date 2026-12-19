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
class CarBodies private constructor(saved: Map<Int, CarBody>) : SavedData() {
    private val byId: MutableMap<Int, CarBody> = saved.toMutableMap()

    operator fun get(id: Int): CarBody? = byId[id]

    /** Keeps [body], and says its number. */
    fun add(body: CarBody): Int {
        val id = (byId.keys.maxOrNull() ?: 0) + 1
        byId[id] = body
        setDirty()
        return id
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

        private val CODEC: Codec<CarBodies> = NUMBERED.listOf().fieldOf("bodies").codec().xmap(
            { numbered -> CarBodies(numbered.associate { it.id to it.body }) },
            { bodies -> bodies.byId.map { (id, body) -> Numbered(id, body) } },
        )

        private val TYPE: SavedDataType<CarBodies> =
            SavedDataType(Locomotion.id("car_bodies"), { CarBodies(emptyMap()) }, CODEC, DataFixTypes.LEVEL)

        fun of(level: ServerLevel): CarBodies = level.dataStorage.computeIfAbsent(TYPE)
    }
}
