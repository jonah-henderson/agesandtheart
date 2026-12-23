package io.kotest.provided

import co.voik.agesandtheart.MinecraftRegistries
import co.voik.agesandtheart.NEEDS_REGISTRIES
import co.voik.agesandtheart.server.CheckServers
import io.kotest.core.annotation.Tags
import io.kotest.core.config.AbstractProjectConfig
import io.kotest.core.extensions.Extension
import io.kotest.core.listeners.BeforeSpecListener
import io.kotest.core.spec.Spec
import io.kotest.engine.concurrency.SpecExecutionMode
import io.kotest.engine.coroutines.CoroutineDispatcherFactory
import io.kotest.engine.coroutines.ThreadPerSpecCoroutineContextFactory

/**
 * The suite's one piece of project configuration, found by Kotest at this name in every test task.
 *
 * Specs run one at a time, except on several servers, where as many run at once as there are servers; see the note on
 * the `test` task for why the offline suite does not.
 */
class ProjectConfig : AbstractProjectConfig() {
    override val extensions: List<Extension> = listOf(RegistriesForTaggedSpecs, CheckServers)

    private val isSideBySide = CheckServers.count > 1

    override val specExecutionMode: SpecExecutionMode =
        if (isSideBySide) SpecExecutionMode.LimitedConcurrency(CheckServers.count) else SpecExecutionMode.Sequential

    /** A check blocks its thread while a server answers, so specs only run side by side on threads of their own. */
    override val coroutineDispatcherFactory: CoroutineDispatcherFactory? =
        if (isSideBySide) ThreadPerSpecCoroutineContextFactory else null
}

/**
 * Stands Minecraft's registries up before any spec tagged [NEEDS_REGISTRIES] runs, so **the tag is the
 * fixture**: a spec that says it needs them has them, whether it runs alone or after another that happened
 * to bootstrap first.
 *
 * Before a spec rather than when it is built, because Kotest constructs every spec to discover its tests and
 * a filtered-out one must pay nothing.
 */
object RegistriesForTaggedSpecs : BeforeSpecListener {
    override suspend fun beforeSpec(spec: Spec) {
        val tags = spec.javaClass.getAnnotation(Tags::class.java)?.values.orEmpty()
        if (NEEDS_REGISTRIES in tags) MinecraftRegistries.ensureStoodUp()
    }
}
