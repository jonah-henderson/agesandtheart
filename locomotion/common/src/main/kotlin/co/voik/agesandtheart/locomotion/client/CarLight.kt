package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.RailCar
import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.CarBodyOf
import co.voik.agesandtheart.locomotion.ride.CarFrame
import co.voik.agesandtheart.locomotion.ride.CarPose
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.util.LightCoordsUtil
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.CardinalLighting
import net.minecraft.world.level.LightLayer
import net.minecraft.world.phys.Vec3
import org.joml.Quaterniond
import org.joml.Quaternionf
import org.joml.Vector3f
import java.util.WeakHashMap

/** A car's body standing in the world: its floor at [floorAt], [turned] about it. */
class CarInTheWorld(val body: CarBody, val floorAt: Vec3, val turned: Quaternionf) {

    /** Where in the world the middle of [cell] is. */
    fun worldPositionOf(cell: BlockPos): BlockPos {
        val within = body.fromFloor(cell).add(HALF_A_BLOCK, HALF_A_BLOCK, HALF_A_BLOCK)
        val offset = turned.transform(Vector3f(within.x.toFloat(), within.y.toFloat(), within.z.toFloat()))
        return BlockPos.containing(floorAt.x + offset.x, floorAt.y + offset.y, floorAt.z + offset.z)
    }

    /** The cell of the body [point] in the world is in. */
    fun cellAt(point: Vec3): BlockPos {
        val offset = point.subtract(floorAt)
        val unturned = Quaternionf(turned).conjugate().transform(Vector3f(offset.x.toFloat(), offset.y.toFloat(), offset.z.toFloat()))
        val middle = body.floorMiddle
        return BlockPos.containing(unturned.x + middle.x, unturned.y + middle.y, unturned.z + middle.z)
    }

    /** It with what is turned as [turn] says apart from the car, for the shades on that. */
    fun turnedBy(turn: Quaternionf): CarInTheWorld = CarInTheWorld(body, floorAt, Quaternionf(turned).mul(turn))

    /** The world's shades for each face, each of the car's directions shaded by where it points in the world now. */
    fun shades(world: CardinalLighting): CardinalLighting {
        fun shadeOf(direction: Direction): Float {
            val pointing = turned.transform(Vector3f(direction.unitVec3.x.toFloat(), direction.unitVec3.y.toFloat(), direction.unitVec3.z.toFloat()))
            val alongX = pointing.x * pointing.x * (if (pointing.x > 0) world.east else world.west)
            val alongY = pointing.y * pointing.y * (if (pointing.y > 0) world.up else world.down)
            val alongZ = pointing.z * pointing.z * (if (pointing.z > 0) world.south else world.north)
            return alongX + alongY + alongZ
        }
        return CardinalLighting(
            shadeOf(Direction.DOWN), shadeOf(Direction.UP), shadeOf(Direction.NORTH),
            shadeOf(Direction.SOUTH), shadeOf(Direction.WEST), shadeOf(Direction.EAST),
        )
    }

    companion object {
        private const val HALF_A_BLOCK = 0.5

        /** [car] as it stands [partialTicks] past its last tick, where its pose and body have arrived. */
        fun of(car: RailCar, partialTicks: Float): CarInTheWorld? {
            val level = car.level() as? ClientLevel ?: return null
            val now = car.pose ?: return null
            val before = car.poseBefore ?: return null
            val line = LinesSeen.line(level, car.lineId) ?: return null
            return CarInTheWorld(CarBodyOf.line(level, line), car.getPosition(partialTicks), turnedBetween(before, now, partialTicks))
        }

        fun turnedBetween(before: CarPose, now: CarPose, partialTicks: Float): Quaternionf =
            Quaternionf(Quaterniond(before.turned).slerp(now.turned, partialTicks.toDouble()))
    }
}

/**
 * The light in and about a car's body, as the body would have it standing in the world: the world's light where the cells
 * just outside it are, and the light its own lamps give, spread through its cells as vanilla spreads light, daylight falling
 * straight down through open cells without fading. Its grid is the body's cells and one more all round; beyond it, the
 * world's light is the car's.
 */
class CarLight private constructor(private val corner: BlockPos, private val size: BlockPos, private val block: ByteArray, private val sky: ByteArray) {

    private fun indexOf(cell: BlockPos): Int? {
        val x = cell.x - corner.x
        val y = cell.y - corner.y
        val z = cell.z - corner.z
        val isInside = x in 0..<size.x && y in 0..<size.y && z in 0..<size.z
        return if (isInside) (y * size.z + z) * size.x + x else null
    }

    /** The [layer] light in [cell] of the body, or null beyond its grid, where the world's is. */
    fun brightness(layer: LightLayer, cell: BlockPos): Int? {
        val index = indexOf(cell) ?: return null
        return when (layer) {
            LightLayer.BLOCK -> block[index].toInt()
            LightLayer.SKY -> sky[index].toInt()
        }
    }

    companion object {
        private const val FULL = 15

        private class Made(val tick: Long, val light: CarLight)

        private val madeThisTick = WeakHashMap<RailCar, Made>()

        /** [car]'s light this tick, standing as [standing], made once a tick. */
        fun of(car: RailCar, standing: CarInTheWorld, level: ClientLevel): CarLight {
            madeThisTick[car]?.takeIf { it.tick == level.gameTime && it.light.fits(standing.body) }?.let { return it.light }
            return spreadThrough(standing, level).also { madeThisTick[car] = Made(level.gameTime, it) }
        }

        /** The light at [entity], where it rides or stands in a car, as the car's blocks are lit there; null where it is in none. */
        @JvmStatic
        fun aboard(entity: Entity, partialTicks: Float): Int? {
            val car = entity.vehicle as? RailCar ?: CarFrame.carOf(entity) ?: return null
            val level = car.level() as? ClientLevel ?: return null
            val standing = CarInTheWorld.of(car, partialTicks) ?: return null
            val light = of(car, standing, level)
            val cell = standing.cellAt(entity.getLightProbePosition(partialTicks))
            val worldPosition = standing.worldPositionOf(cell)
            val blockLight = light.brightness(LightLayer.BLOCK, cell) ?: level.getBrightness(LightLayer.BLOCK, worldPosition)
            val skyLight = light.brightness(LightLayer.SKY, cell) ?: level.getBrightness(LightLayer.SKY, worldPosition)
            return LightCoordsUtil.pack(blockLight, skyLight)
        }

        private fun spreadThrough(standing: CarInTheWorld, level: ClientLevel): CarLight {
            val body = standing.body
            val cells = body.blocks.keys
            val corner = BlockPos(cells.minOf { it.x } - 1, cells.minOf { it.y } - 1, cells.minOf { it.z } - 1)
            val size = BlockPos(cells.maxOf { it.x } + 2 - corner.x, cells.maxOf { it.y } + 2 - corner.y, cells.maxOf { it.z } + 2 - corner.z)
            val empty = CarLight(corner, size, ByteArray(size.x * size.y * size.z), ByteArray(size.x * size.y * size.z))
            val shell = BlockPos.betweenClosed(corner, corner.offset(size.x - 1, size.y - 1, size.z - 1)).map(BlockPos::immutable).filter { cell ->
                val isOnAFace = cell.x == corner.x || cell.y == corner.y || cell.z == corner.z ||
                    cell.x == corner.x + size.x - 1 || cell.y == corner.y + size.y - 1 || cell.z == corner.z + size.z - 1
                isOnAFace
            }
            fun worldLight(layer: LightLayer) = shell.associateWith { level.getBrightness(layer, standing.worldPositionOf(it)) }
            val lamps = body.blocks.filterValues { it.lightEmission > 0 }.mapValues { (_, state) -> state.lightEmission }
            fun dampening(cell: BlockPos) = body.blocks[cell]?.lightDampening ?: 0
            empty.spread(empty.block, worldLight(LightLayer.BLOCK) + lamps, ::dampening, fallsWithoutFading = false)
            empty.spread(empty.sky, worldLight(LightLayer.SKY), ::dampening, fallsWithoutFading = true)
            return empty
        }
    }

    private fun fits(body: CarBody): Boolean = body.blocks.keys.all { indexOf(it) != null }

    /**
     * Spreads light from [seeds] through the grid into [levels], brightest first, losing a step a cell or more where a cell
     * damps it; where [fallsWithoutFading], full light going straight down through a cell that damps nothing loses none.
     */
    private fun spread(levels: ByteArray, seeds: Map<BlockPos, Int>, dampening: (BlockPos) -> Int, fallsWithoutFading: Boolean) {
        val byLevel = Array(FULL + 1) { ArrayDeque<BlockPos>() }
        for ((cell, level) in seeds) {
            val index = indexOf(cell) ?: continue
            if (level > levels[index]) {
                levels[index] = level.toByte()
                byLevel[level].addLast(cell)
            }
        }
        for (level in FULL downTo 1) {
            val queue = byLevel[level]
            while (queue.isNotEmpty()) {
                val cell = queue.removeFirst()
                val index = indexOf(cell) ?: continue
                if (levels[index].toInt() != level) continue
                for (direction in Direction.entries) {
                    val next = cell.relative(direction)
                    val nextIndex = indexOf(next) ?: continue
                    val damped = dampening(next)
                    val fallsFreely = fallsWithoutFading && direction == Direction.DOWN && level == FULL && damped == 0
                    val reaching = if (fallsFreely) level else level - maxOf(1, damped)
                    if (reaching > levels[nextIndex]) {
                        levels[nextIndex] = reaching.toByte()
                        byLevel[reaching].addLast(next)
                    }
                }
            }
        }
    }
}
