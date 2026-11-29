package co.voik.agesandtheart.station

import net.minecraft.core.BlockPos
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.particles.SimpleParticleType
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvent
import net.minecraft.sounds.SoundEvents
import net.minecraft.util.StringRepresentable
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.block.state.properties.EnumProperty

/**
 * The machines behind the fine grades (design §7.1.2): the grinder serves the ink ladder and the pulper
 * the paper ladder. Each is one block, and runs only while [needs] stand beside it.
 */
enum class Station(
    val key: String,
    val recipeName: String,
    val needs: List<MachineNeed>,
    val workTicks: Int,
    val finishSound: SoundEvent,
    val workingParticle: SimpleParticleType,
) {
    GRINDER(
        key = "grinder",
        recipeName = "grinding",
        needs = listOf(MachineNeed.POWER, MachineNeed.GRINDSTONE),
        workTicks = GRINDING_TICKS,
        finishSound = SoundEvents.GRINDSTONE_USE,
        workingParticle = ParticleTypes.ASH,
    ),
    PULPER(
        key = "pulper",
        recipeName = "pulping",
        needs = listOf(MachineNeed.POWER, MachineNeed.WATER),
        workTicks = PULPING_TICKS,
        finishSound = SoundEvents.BREWING_STAND_BREW,
        workingParticle = ParticleTypes.SPLASH,
    ),
    ;

    companion object {
        /** How many ticks of a run each tick does while supercharged: twice as fast (design §7.1.2). */
        const val SUPERCHARGED_PACE = 2

        /** How many supercharged runs one charge pays for. */
        const val RUNS_FOR_A_CHARGE = 9
    }

    private val needsBesidesPower: List<MachineNeed> get() = needs - MachineNeed.POWER

    /** Whether every need but power stands beside the station at [pos]; the block entity reads power less often. */
    fun hasItsOtherNeeds(level: BlockGetter, pos: BlockPos): Boolean = needsBesidesPower.all { it.isMetAround(level, listOf(pos)) }

    /**
     * Takes whatever a finished run costs its neighbours: the grindstone's wear, a level of the pulper's cauldron. Power
     * is paid for in charges, by the block entity.
     */
    fun spendNeeds(level: ServerLevel, pos: BlockPos) {
        for (need in needsBesidesPower) {
            val meeting = need.meetingAround(level, listOf(pos)).firstOrNull() ?: continue
            need.spend(level, meeting)
        }
    }
}

/** A furnace's smelt, for a deretheni ground to dust. */
private const val GRINDING_TICKS = 200

/** Longer than grinding: wood is cooked down, not broken. */
private const val PULPING_TICKS = 300

/** What a station is doing, as a block state so it reads across a room. */
enum class StationActivity(private val key: String) : StringRepresentable {
    /** Nothing to work on. */
    IDLE("idle"),

    WORKING("working"),

    /** Something to work on, and a neighbour missing or the output full. */
    STALLED("stalled"),
    ;

    override fun getSerializedName(): String = key

    companion object {
        val PROPERTY: EnumProperty<StationActivity> = EnumProperty.create("activity", StationActivity::class.java)
    }
}
