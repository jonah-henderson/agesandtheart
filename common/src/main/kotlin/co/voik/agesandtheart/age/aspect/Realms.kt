package co.voik.agesandtheart.age.aspect

/**
 * Vanilla's three worlds as a part of an Age names one of them: `end sky`, `nether air`. The same names their rocks are
 * written by, so a page means one world wherever it is said.
 */
object Realms {
    const val OVERWORLD = "overworld"
    const val NETHER = "nether"
    const val END = "end"

    /** Which world a part is taken from. Unsaid is the overworld, a template saying its own. */
    fun parameter(help: String) = Parameter("world", listOf(Parameter.DEFAULT, OVERWORLD, NETHER, END), help = help)
}
