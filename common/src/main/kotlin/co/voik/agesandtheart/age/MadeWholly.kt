package co.voik.agesandtheart.age

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder

/** The blocks an Age is wholly made of, by id, `all stone age`, and those it keeps as well, named for some one thing in it. */
data class MadeWholly(val of: Set<String>, val butFor: Set<String> = emptySet()) {
    companion object {
        private val BLOCKS: Codec<Set<String>> = Codec.STRING.listOf().xmap({ it.toSet() }, { it.sorted() })

        val CODEC: Codec<MadeWholly> = RecordCodecBuilder.create { instance ->
            instance.group(
                BLOCKS.fieldOf("of").forGetter(MadeWholly::of),
                BLOCKS.optionalFieldOf("but_for", emptySet()).forGetter(MadeWholly::butFor),
            ).apply(instance, ::MadeWholly)
        }
    }
}
