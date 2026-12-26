package co.voik.agesandtheart.worldgen.biome

/**
 * How a generator weighs what a book said of its biomes ([BiomePreference.entriesApplied]): every weight against the strongest
 * asked for, and a biome named taking the land nobody spoke of. Taken from the generator an Age was written by, so the
 * generator, the setting its spending reads and its danger all judge its biomes alike.
 */
data class BiomeWeighing(val byTheStrongest: Boolean, val namesTakeTheLand: Boolean) {
    companion object {
        /** As biomes were weighed before either: each weight as it stands, and nothing taking the land. */
        val AS_FIRST_WRITTEN = BiomeWeighing(byTheStrongest = false, namesTakeTheLand = false)

        private const val FIRST_GENERATOR_WEIGHING_BY_THE_STRONGEST = 31
        private const val FIRST_GENERATOR_WHERE_NAMES_TAKE_THE_LAND = 31

        fun ofGenerator(version: Int): BiomeWeighing = BiomeWeighing(
            byTheStrongest = version >= FIRST_GENERATOR_WEIGHING_BY_THE_STRONGEST,
            namesTakeTheLand = version >= FIRST_GENERATOR_WHERE_NAMES_TAKE_THE_LAND,
        )
    }
}
