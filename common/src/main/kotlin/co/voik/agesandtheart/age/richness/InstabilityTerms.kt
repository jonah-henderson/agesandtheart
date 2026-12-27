package co.voik.agesandtheart.age.richness

import co.voik.agesandtheart.AgeConfig
import co.voik.agesandtheart.InstabilityMode
import co.voik.agesandtheart.age.AgeComposition
import co.voik.agesandtheart.age.AgeTemplate
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.server.MinecraftServer

/**
 * What an Age is charged for, settled as it is written and kept on its recipe and its book, so that a server changing
 * its mind changes only the Ages written afterwards.
 */
data class InstabilityTerms(
    val mode: InstabilityMode = InstabilityMode.INCOHERENCE,
    /** How rich the book was, in points ([Richness]); nought where the [mode] does not ask. */
    val richness: Int = 0,
    /** How long the Age lasts where its richness collapses it, in ticks from its first ground. */
    val lastsTicks: Int = 0,
) {
    val collapsesFromRichness: Boolean get() = richness >= Richness.COLLAPSES_AT

    /** Whether the Age is over before anybody could link to it. */
    val isOverAtOnce: Boolean get() = collapsesFromRichness && lastsTicks == 0

    companion object {
        /** What an Age written before a server had a choice is charged for. */
        val BEFORE_THE_CHOICE = InstabilityTerms()

        private const val TICKS_PER_SECOND = 20

        /** What this server would charge an Age of [composition] for, written now. */
        fun asOfNow(server: MinecraftServer, composition: AgeComposition?, template: AgeTemplate, seed: Long): InstabilityTerms {
            val mode = AgeConfig.instabilityMode.get()
            if (!mode.chargesForRichness || composition == null) return InstabilityTerms(mode)
            return InstabilityTerms(
                mode,
                Richness.of(server, composition, template, seed),
                AgeConfig.richAgesLastSeconds.get() * TICKS_PER_SECOND,
            )
        }

        val CODEC: Codec<InstabilityTerms> = RecordCodecBuilder.create { instance ->
            instance.group(
                InstabilityMode.CODEC.fieldOf("mode").forGetter(InstabilityTerms::mode),
                Codec.INT.optionalFieldOf("richness", 0).forGetter(InstabilityTerms::richness),
                Codec.INT.optionalFieldOf("lasts", 0).forGetter(InstabilityTerms::lastsTicks),
            ).apply(instance, ::InstabilityTerms)
        }

        val STREAM_CODEC: StreamCodec<ByteBuf, InstabilityTerms> = StreamCodec.composite(
            InstabilityMode.STREAM_CODEC, InstabilityTerms::mode,
            ByteBufCodecs.VAR_INT, InstabilityTerms::richness,
            ByteBufCodecs.VAR_INT, InstabilityTerms::lastsTicks,
            ::InstabilityTerms,
        )
    }
}
