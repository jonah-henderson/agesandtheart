package co.voik.agesandtheart.compat

import co.voik.agesandtheart.Constants
import co.voik.agesandtheart.platform.Services
import co.voik.ephemeris.RuntimeLevelEvents
import net.minecraft.server.MinecraftServer
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelAccessor
import java.lang.reflect.Method

/**
 * Tells Create Fly, the Fabric port of Create, of the levels it does not see open or close.
 *
 * Create keeps its redstone links and its kinetic networks by level, made ready for each level in the server's
 * `createLevels` and dropped as the server stops. An Age opens and closes between the two, so links in one found no
 * network and warned every tick, and an Age closed was held for as long as the server ran. On the client it makes links
 * ready for every `ClientLevel` and never drops one, which a player only passing through a portal hardly notices and a
 * linking panel, which stands up a level each time it opens, does.
 *
 * **Reached by name rather than compiled against.** Create Fly's class tweaker puts interfaces of its own on vanilla's
 * containers, and Loom applies a dependency's tweaker to the game we compile against, so a build that named its classes
 * could come to need them. It is also a port of a port: where a name has moved this says so once and stands aside.
 *
 * A dedicated server loads this too, so a client's level is only ever a [Level] here.
 *
 * Create itself on NeoForge hears `LevelEvent.Load` and `Unload`, which Ephemeris posts, and has none of these classes.
 */
object CreateLevels {

    private const val CREATE = "create"
    private const val ROOT = "com.zurrtum.create"

    /** The methods of Create's that a level is passed to, each already bound to what it is called on. */
    private class Bridge(
        private val makesReady: List<(Level) -> Unit>,
        private val dropsNetworks: List<(Level) -> Unit>,
        private val dropsTheRest: List<(Level) -> Unit>,
    ) {
        fun makeReady(level: Level) = makesReady.forEach { it(level) }
        fun dropNetworks(level: Level) = dropsNetworks.forEach { it(level) }
        fun dropTheRest(level: Level) = dropsTheRest.forEach { it(level) }
    }

    /** Null where Create Fly is not installed, or is not shaped as expected. Found once, after every mod has begun. */
    private val bridge: Bridge? by lazy(::findBridge)

    /** The client level last seen to be the player's, which Create is told of once it no longer is. */
    private var playersLevel: Level? = null

    fun attach() {
        RuntimeLevelEvents.whenOpened { level -> bridge?.makeReady(level) }
        RuntimeLevelEvents.whenClosing { level ->
            bridge?.dropNetworks(level)
            bridge?.dropTheRest(level)
        }
    }

    /** The end of a client tick in [level], or in none. Create drops the rest of what it keeps of a level left itself. */
    fun clientTick(level: Level?, integratedServer: MinecraftServer?) {
        val left = playersLevel
        if (left === level) return
        playersLevel = level
        if (left != null) dropClientNetworks(left, integratedServer)
    }

    /** A client level of ours, never the player's, done with. */
    fun previewClosed(level: Level, integratedServer: MinecraftServer?) {
        dropClientNetworks(level, integratedServer)
        bridge?.dropTheRest(level)
    }

    /**
     * Create keeps both sides' networks in the same maps, which a singleplayer world's server reads as it ticks. So they
     * are only ever taken from on its thread, where there is one.
     */
    private fun dropClientNetworks(level: Level, integratedServer: MinecraftServer?) {
        val bridge = bridge ?: return
        if (integratedServer == null) bridge.dropNetworks(level) else integratedServer.execute { bridge.dropNetworks(level) }
    }

    private fun findBridge(): Bridge? {
        if (!Services.PLATFORM.isModLoaded(CREATE)) return null
        val create = try {
            Class.forName("$ROOT.Create")
        } catch (_: ClassNotFoundException) {
            return null
        }
        return try {
            val links = checkNotNull(create.getField("REDSTONE_LINK_NETWORK_HANDLER").get(null))
            val kinetics = checkNotNull(create.getField("TORQUE_PROPAGATOR").get(null))
            Bridge(
                makesReady = listOf(taking(links, "onLoadWorld"), taking(kinetics, "onLoadWorld")),
                dropsNetworks = listOf(taking(links, "onUnloadWorld"), taking(kinetics, "onUnloadWorld")),
                dropsTheRest = listOf(
                    takingStatically("$ROOT.catnip.data.WorldAttached", "invalidateWorld"),
                    takingStatically("$ROOT.content.kinetics.drill.CobbleGenOptimisation", "invalidateWorld"),
                    forgettingInventories("$ROOT.foundation.item.ItemHelper"),
                    forgettingInventories("$ROOT.foundation.fluid.FluidHelper"),
                ),
            )
        } catch (moved: ReflectiveOperationException) {
            standAside(moved)
        } catch (notYetMade: IllegalStateException) {
            standAside(notYetMade)
        }
    }

    private fun standAside(why: Exception): Bridge? {
        Constants.LOG.warn("Create is not the shape expected, so its redstone links will not work in an Age", why)
        return null
    }

    private fun taking(receiver: Any, name: String): (Level) -> Unit = bound(methodOf(receiver.javaClass, name), receiver)

    private fun takingStatically(owner: String, name: String): (Level) -> Unit =
        bound(methodOf(Class.forName(owner), name), receiver = null)

    /**
     * Drops what [owner] remembers of a level's inventories. Create keeps every one a chute, an arm or a pipe has used
     * and forgets none, each holding the level it was in. It only ever does so on the server.
     */
    private fun forgettingInventories(owner: String): (Level) -> Unit {
        val field = Class.forName(owner).getDeclaredField("INV_CACHE").apply { isAccessible = true }
        val remembered = field.get(null) as MutableMap<*, *>
        return { level -> if (!level.isClientSide) remembered.values.removeIf { it != null && levelOf(it) === level } }
    }

    private fun levelOf(inventory: Any): Any? = inventory.javaClass.getField("world").get(inventory)

    private fun methodOf(owner: Class<*>, name: String): Method = owner.getMethod(name, LevelAccessor::class.java)

    private fun bound(method: Method, receiver: Any?): (Level) -> Unit = { level -> method.invoke(receiver, level) }
}
