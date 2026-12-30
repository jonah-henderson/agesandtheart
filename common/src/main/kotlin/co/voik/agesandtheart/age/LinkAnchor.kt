package co.voik.agesandtheart.age

import co.voik.agesandtheart.age.aspect.Aspect
import com.mojang.serialization.Codec
import com.mojang.serialization.DataResult
import com.mojang.serialization.codecs.RecordCodecBuilder

/**
 * What a link into an Age arrives at — `arrival in jungle`, `arrival near bastion`, `arrival in sea`: a part of the world
 * and the members of it named, none meaning any of it, and whether the link arrives beside it rather than in it.
 */
data class LinkAnchor(val aspect: Aspect, val members: Set<String> = emptySet(), val isNear: Boolean = false) {
    companion object {
        private val ASPECT: Codec<Aspect> = Codec.STRING.comapFlatMap(
            { key -> Aspect.entries.firstOrNull { it.key == key }?.let { DataResult.success(it) } ?: DataResult.error { "'$key' is no part of the world" } },
            Aspect::key,
        )

        val CODEC: Codec<LinkAnchor> = RecordCodecBuilder.create { instance ->
            instance.group(
                ASPECT.fieldOf("aspect").forGetter(LinkAnchor::aspect),
                Codec.STRING.listOf().xmap({ it.toSet() }, { it.sorted() })
                    .optionalFieldOf("members", emptySet()).forGetter(LinkAnchor::members),
                Codec.BOOL.optionalFieldOf("near", false).forGetter(LinkAnchor::isNear),
            ).apply(instance, ::LinkAnchor)
        }
    }
}

/**
 * Whether this rules out by name everything [anchor] would arrive at: `no zombie` against `arrival in zombie`. A structure
 * or a biome never is, since one is put there for the arrival alone: `no villages` with `arrival in villages` is an Age of
 * one village.
 */
internal fun AgeComposition.strikes(anchor: LinkAnchor): Boolean {
    if (anchor.aspect == Aspect.STRUCTURES || anchor.aspect == Aspect.BIOMES) return false
    val pool = anchor.aspect.pool ?: return false
    val struck = optionsFor(anchor.aspect, 0).skewOn(pool).struck
    return anchor.members.isNotEmpty() && anchor.members.all { it in struck }
}
