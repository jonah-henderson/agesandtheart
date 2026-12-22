package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.ItemsHeld
import co.voik.agesandtheart.locomotion.cargo.CargoTransfer
import co.voik.agesandtheart.locomotion.body.Squared
import co.voik.agesandtheart.locomotion.body.StandingCars
import java.util.WeakHashMap
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/**
 * Whether a car carries a living rider or storage holding items, as priority asks: off its blocks in the world where it
 * stands as blocks, any mod's storage as cargo reaches it, and otherwise off its car and its body. A car on ground nobody has loaded counts only its seated players.
 * What a moving body holds never changes, so it is worked out once a body.
 */
class WhatCarsCarry {
    private val loadedBodies = WeakHashMap<CarBody, Boolean>()

    /** Whether [line]'s car, built of [body] and seen as [car] where it is loaded, carries anything living. */
    fun isOccupied(line: RailLine, body: CarBody, car: RailCar?, level: ServerLevel): Boolean {
        if (line.seated.isNotEmpty()) return true
        val standing = StandingCars.of(level)[line.id]
        if (standing != null) return level.getEntitiesOfClass(LivingEntity::class.java, worldBoxOf(body, standing.squared)).isNotEmpty()
        if (car == null) return false
        if (car.passengers.any { it is LivingEntity }) return true
        val pose = car.solidPose() ?: return false
        val bounds = body.bounds.inflate(ABOARD_WITHIN)
        val across = Vec3(bounds.xsize, bounds.ysize, bounds.zsize).length()
        val near = level.getEntitiesOfClass(LivingEntity::class.java, AABB.ofSize(pose.placeFromFloor(bounds.center), across, across, across))
        return near.any { bounds.contains(pose.fromFloorOf(it.position())) }
    }

    /** Whether [line]'s car, built of [body], has a container on board holding items. */
    fun isLoaded(line: RailLine, body: CarBody, level: ServerLevel): Boolean {
        val standing = StandingCars.of(level)[line.id]
        if (standing != null) {
            fun holdsItems(cell: BlockPos): Boolean {
                val position = standing.squared.worldOf(cell)
                val isStorage = level.isLoaded(position) && level.getBlockEntity(position) != null
                return isStorage && CargoTransfer.STORAGE.hasItemsIn(level, position)
            }
            return body.blocks.keys.any(::holdsItems)
        }
        return loadedBodies.getOrPut(body) { holdsItemsInItsBlockEntities(body, level) }
    }

    private fun holdsItemsInItsBlockEntities(body: CarBody, level: ServerLevel): Boolean =
        body.blockEntities.values.any { ItemsHeld.anyIn(it, level.registryAccess()) }

    /** The world box [body]'s cells fill where it stands as blocks, as [squared] puts it: inside its walls, not on the platform. */
    private fun worldBoxOf(body: CarBody, squared: Squared): AABB {
        val corners = body.blocks.keys.map(squared::worldOf).ifEmpty { listOf(squared.origin) }
        val lowest = Vec3(corners.minOf { it.x }.toDouble(), corners.minOf { it.y }.toDouble(), corners.minOf { it.z }.toDouble())
        val highest = Vec3(corners.maxOf { it.x } + 1.0, corners.maxOf { it.y } + 1.0, corners.maxOf { it.z } + 1.0)
        return AABB(lowest, highest)
    }

    private companion object {
        /** How far outside a moving car's blocks something on its roof or against it still rides it, in blocks. */
        const val ABOARD_WITHIN = 0.5
    }
}
