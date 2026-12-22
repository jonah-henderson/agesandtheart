package co.voik.agesandtheart.locomotion.track

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.BlockGetter
import kotlin.math.ceil

/**
 * The heights a turntable's deck is built at, about rails at [railsY], for what draws it and what finds the part of it a
 * player aims at: its boards under the rails, or over them for one [Turntable.isSuspended], the girders beyond them, and the
 * post down (or up) to what carries it at [carriedFromY], where its ring rail lies. Where nothing carries it, the post and
 * the ring stand a short way off.
 */
class DeckShape(val turntable: Turntable, railsY: Double, carriedFromY: Double?) {
    /** Away from the rails, toward what carries the deck. */
    val outward: Double = if (turntable.isSuspended) 1.0 else -1.0
    val width: Double = ceil(turntable.gauge.railsApart + PLATFORM_BEYOND_THE_RAILS).coerceAtLeast(1.0)
    val boardsNear: Double = railsY + outward * if (turntable.isSuspended) BRIDGE_OVER_THE_RAILS else PLATFORM_BELOW_THE_RAILS
    val boardsFar: Double = boardsNear + outward * PLATFORM_THICKNESS
    val girderMiddle: Double = boardsFar + outward * GIRDER_THICKNESS / 2
    val girdersFar: Double = boardsFar + outward * GIRDER_THICKNESS
    val carriedFrom: Double = carriedFromY ?: (girdersFar + outward * POST_WITH_NOTHING_NEAR)
    val ringY: Double = carriedFrom - outward * RING_THICKNESS / 2

    companion object {
        /** A turntable's platform: how far beyond its rails, below them and how thick, in blocks. */
        const val PLATFORM_BEYOND_THE_RAILS = 0.6
        const val PLATFORM_BELOW_THE_RAILS = 0.12
        const val PLATFORM_THICKNESS = 0.25

        /** How far over the rails a suspended deck's boards are, how thick its girders and its post, and how far off its post and ring stand with nothing near. */
        const val BRIDGE_OVER_THE_RAILS = 0.3
        const val GIRDER_THICKNESS = 0.2
        const val POST_THICKNESS = 0.35
        const val POST_WITH_NOTHING_NEAR = 0.5
        const val RING_THICKNESS = 0.15

        /** How far a deck looks for what carries it. */
        private const val SUPPORT_REACH = 24

        /**
         * The height of what carries [turntable] at [pivot]: the top of the first solid block under it, or for one suspended the
         * bottom of the first over it, within reach; null where there is none.
         */
        fun carriedFromYOf(pivot: BlockPos, turntable: Turntable, level: BlockGetter): Double? {
            val step = if (turntable.isSuspended) Direction.UP else Direction.DOWN
            for (distance in 1..SUPPORT_REACH) {
                val position = pivot.relative(step, distance)
                val shape = level.getBlockState(position).getCollisionShape(level, position)
                if (shape.isEmpty) continue
                return position.y + if (turntable.isSuspended) shape.min(Direction.Axis.Y) else shape.max(Direction.Axis.Y)
            }
            return null
        }
    }
}
