package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.client.sendToServer
import co.voik.agesandtheart.locomotion.body.BodyBytes
import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.CarBodyPiecePayload
import co.voik.agesandtheart.locomotion.body.WantCarBodyPayload
import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.Level

/** The car bodies a client has been sent, asked for as a line needs one and kept until it leaves the server. */
object BodiesSeen {
    private data class Key(val dimension: ResourceKey<Level>, val id: Int)

    private val bodies = mutableMapOf<Key, CarBody>()
    private val lastForLine = mutableMapOf<Key, CarBody>()
    private val asked = mutableSetOf<Key>()
    private val arriving = mutableMapOf<Key, Array<ByteArray?>>()

    /** The body numbered [id] in [level], asked for if it has not been: null until it arrives. */
    fun body(level: Level, id: Int): CarBody? {
        val key = Key(level.dimension(), id)
        bodies[key]?.let { return it }
        if (asked.add(key)) sendToServer(WantCarBodyPayload(id))
        return null
    }

    /** The body numbered [bodyId] the car on line [lineId] is built of, or the last it was seen built of until that arrives. */
    fun bodyOfLine(level: Level, lineId: Int, bodyId: Int): CarBody? {
        val key = Key(level.dimension(), lineId)
        val body = body(level, bodyId) ?: return lastForLine[key]
        lastForLine[key] = body
        return body
    }

    fun received(payload: CarBodyPiecePayload) {
        val key = Key(payload.dimension, payload.id)
        val pieces = arriving.getOrPut(key) { arrayOfNulls(payload.pieces) }
        if (pieces.size != payload.pieces || payload.index !in pieces.indices) return arriving.remove(key).let { }
        pieces[payload.index] = payload.bytes
        if (pieces.any { it == null }) return
        arriving.remove(key)
        val whole = pieces.fold(ByteArray(0)) { sofar, piece -> sofar + (piece ?: ByteArray(0)) }
        BodyBytes.bodyFrom(whole)?.let { bodies[key] = it }
    }

    fun forget() {
        bodies.clear()
        lastForLine.clear()
        asked.clear()
        arriving.clear()
    }
}
