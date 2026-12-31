package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.CarBodyOf
import co.voik.agesandtheart.locomotion.body.Squared
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos

/**
 * Has the blocks of a car standing in the world pick among their textures by their cells, as they do while it moves, and not
 * by where they stand: a block like deepslate, turned one way or another by its position, would change as the car stops or goes.
 */
object StandingTextures {
    private class Standing(val lineId: Int, val squared: Squared, val body: CarBody) {
        fun isAs(other: Standing) = lineId == other.lineId && squared == other.squared && body === other.body
    }

    private var level: ClientLevel? = null
    private var standing: List<Standing> = emptyList()

    /** Each block of a standing car's cell, by its place in the world. Never changed once here, as sections are meshed on other threads. */
    @Volatile
    private var cells = Long2ObjectOpenHashMap<BlockPos>()

    /** The position the block at [position] picks its textures by. */
    @JvmStatic
    fun pickedBy(position: BlockPos): BlockPos {
        val now = cells
        return if (now.isEmpty()) position else now.get(position.asLong()) ?: position
    }

    fun tick(minecraft: Minecraft) {
        val levelNow = minecraft.level
        val before = if (levelNow === level) standing else emptyList()
        val now = levelNow?.let(::standingIn).orEmpty()
        level = levelNow
        val isAsBefore = now.size == before.size && now.zip(before).all { (one, other) -> one.isAs(other) }
        if (isAsBefore && now.size == standing.size) return
        standing = now
        cells = Long2ObjectOpenHashMap<BlockPos>().also { places ->
            for (car in now) for (cell in car.body.blocks.keys) places.put(car.squared.worldOf(cell).asLong(), cell)
        }
        if (levelNow == null) return
        now.filter { car -> before.none(car::isAs) }.forEach { drawAgain(it, levelNow) }
    }

    private fun standingIn(level: ClientLevel): List<Standing> = LinesSeen.linesIn(level).mapNotNull { line ->
        val body = CarBodyOf.line(level, line)
        if (!StandingSeen.isStanding(level, line, body)) return@mapNotNull null
        Squared.of(line.poseAt(LinesSeen.clock.time), body)?.let { Standing(line.id, it, body) }
    }

    /** Has the sections [car] stands in meshed again, since its blocks may have been before it was known to stand. */
    private fun drawAgain(car: Standing, level: ClientLevel) {
        val box = car.squared.worldBoxOf(car.body.box)
        fun sectionOf(block: Int) = SectionPos.blockToSectionCoord(block)
        level.setSectionRangeDirty(
            sectionOf(box.minX()), sectionOf(box.minY()), sectionOf(box.minZ()),
            sectionOf(box.maxX()), sectionOf(box.maxY()), sectionOf(box.maxZ()),
        )
    }
}
