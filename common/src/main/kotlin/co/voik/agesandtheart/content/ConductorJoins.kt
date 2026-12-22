package co.voik.agesandtheart.content

import net.minecraft.core.BlockPos
import net.minecraft.world.level.BlockGetter

/** Conductors joined other than face to face, such as by a wire, which a charge crosses as it crosses a shared face. */
object ConductorJoins {

    /** What knows of them: the mod whose joins they are. */
    fun interface Source {
        /** The conductors [at] is joined to in [level], each loaded there. */
        fun joinedTo(level: BlockGetter, at: BlockPos): Collection<BlockPos>
    }

    private var source: Source? = null

    fun knownFrom(source: Source) {
        this.source = source
    }

    fun joinedTo(level: BlockGetter, at: BlockPos): Collection<BlockPos> = source?.joinedTo(level, at).orEmpty()
}
