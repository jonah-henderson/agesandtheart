plugins {
    id("multiloader-loader")
    alias(libs.plugins.loom)
}

val modId = project.property("modId") as String

/** Where the dedicated server runs, shared by Loom's run config and the launch spec the checks read. */
val SERVER_RUN_DIR = "runs/server"

/** Where the client runs, shared by Loom's run config and the launch spec the age workshop reads. */
val CLIENT_RUN_DIR = "runs/client"

dependencies {
    // Ephemeris, the mod this one is built on. `implementation` rather than `compileOnly`: the jar has to
    // be on the run classpath for the loader to find a second mod in it, and the classes come from that jar
    // rather than being compiled in.
    implementation(libs.ephemeris.fabric)

    minecraft(libs.minecraft)
    // NO MAPPINGS AT ALL. Mojang stopped obfuscating Java Edition at 26.1, so there are no official
    // mappings published for this version and nothing for them to have mapped — Loom reports exactly that
    // if you ask for them ("Failed to find official mojang mappings for 26.1.2").
    implementation(libs.fabricLoader)
    implementation(libs.fabricApi)

    implementation(libs.flk)

    // Forge Config API Port: NeoForge's config system on Fabric, where there is no built-in one.
    //
    // **Declared, not nested.** The ecosystem rule is that a plain Java library is bundled and a *mod* is
    // declared, and this is a mod — it hooks the loader lifecycle and wants Fabric API. Both manifests say
    // so, so a player missing it is told rather than crashed at.
    //
    // `modImplementation` is gone along with remapping: from 26.1 Minecraft and mods alike are
    // unobfuscated, so the plain configurations are the only ones there are.
    implementation(libs.forgeConfigApiPort.fabric)

    // Cloth Config, compiled against for the settings screen `common` builds where a player has it, and never required.
    compileOnly(libs.clothConfig.fabric) { isTransitive = false }

    // Mod Menu, on the dev client and nowhere else: it is where Fabric opens a mod's config screen, and the one
    // the port carries is ours to look at there. Never in the jar, and never a dependency a player must have.
    localRuntime(libs.modmenu)

    // And its API, compiled against for the Ponder Index on Create's entry there (`create/CreateInModMenu.kt`). Mod Menu
    // loads that entrypoint only where it is installed.
    compileOnly(libs.modmenu) { isTransitive = false }

    // And Cloth Config, so the dev client opens the same settings screen the pack's players do.
    localRuntime(libs.clothConfig.fabric)

    // JEI's API, which `common`'s plugin compiles against here too since its sources are compiled into this jar.
    compileOnly(libs.jei.commonApi)

    // Create Fly, for what of ours its machines have to be told about (`create/`). Never loaded without it.
    compileOnly(libs.createFly) { isTransitive = false }
}

/**
 * Writes down how to start the dedicated server, so a test can start one **without Gradle**.
 *
 * The server checks run inside a Gradle-launched JVM, and a second `./gradlew` from in there would sit
 * waiting on the first one's locks — so the driver launches the server itself. Everything it needs is read
 * off `runServer` rather than reconstructed: Loom configures devlaunchinjector through the task's JVM
 * arguments (`fabric.dli.*`), and guessing at those is how this rots the next time Loom moves.
 *
 * Declaring the run classpath as an **input** is what makes the jars exist: a Gradle file collection
 * carries the tasks that build it, so depending on the collection depends on all of them.
 */
val exportServerLaunch = tasks.register("exportServerLaunch") {
    group = "verification"
    description = "Records the dedicated server's launch command for the server checks to use."

    /**
     * **Never `runServer.map { … }`.** Mapping a `TaskProvider` makes that task the *producer* of the
     * value, so declaring the result as an input makes this task depend on `runServer` **running** — which
     * it did, for seventeen minutes, before anyone noticed the build was not stuck but hosting a server.
     *
     * A plain provider reads the same configuration without claiming the task produced it. The jars still
     * get built, because the classpath collection carries its own producers and those are what an input
     * declaration follows.
     */
    val runClasspath = objects.fileCollection().from(provider { tasks.getByName<JavaExec>("runServer").classpath })
    val launchFile = layout.buildDirectory.file("server-launch.txt")

    inputs.files(runClasspath)
    outputs.file(launchFile)

    /**
     * **`configureLaunch` is what makes the JVM arguments readable at all.** Loom supplies them through a
     * `jvmArgumentProvider` that throws "Cannot get MinecraftProvider before it has been setup" until the
     * game is configured, and an unprimed provider silently contributed *nothing* — which wrote a launch
     * with no `-Dfabric.dli.*` at all, so devlaunchinjector had no config and the server died on start
     * before it could even open a log.
     */
    dependsOn("configureLaunch")

    val runDirectory = file(SERVER_RUN_DIR)

    doLast {
        val runServer = tasks.getByName<JavaExec>("runServer")
        val lines = buildList {
            // Loom only points the task at its run directory as it starts, so the task's own `workingDir`
            // is the project directory here. The declaration below is the same string the run uses.
            add("workingDir\t${runDirectory.absolutePath}")
            add("mainClass\t${runServer.mainClass.get()}")
            // The first of these is an `@argfile` holding `-classpath …`, so the classpath rides along with
            // the JVM arguments and needs no `-cp` of its own.
            val declaredDirectly = runServer.jvmArgs.orEmpty()
            val fromLoomsProvider = runServer.jvmArgumentProviders.flatMap { it.asArguments() }
            (declaredDirectly + fromLoomsProvider).forEach { add("jvmArg\t$it") }
            // Headless. Loom adds this as the run starts, the same way it does the working directory, and a
            // server that opens a window is a server no check can drive.
            add("arg\tnogui")
            runClasspath.files.forEach { add("classpath\t${it.absolutePath}") }
        }
        launchFile.get().asFile.writeText(lines.joinToString("\n", postfix = "\n"))
    }
}

/**
 * The same trick for the **client**, so the age workshop can start a game the way it starts a server.
 *
 * Everything `exportServerLaunch` learned applies here unchanged — a plain provider rather than
 * `runClient.map`, and `configureLaunch` first or Loom's argument provider throws. What differs is that a
 * client carries program arguments as well as JVM ones: the asset index, the assets directory and the
 * offline username all arrive that way, and a client started without them dies looking for its sounds.
 */
val exportClientLaunch = tasks.register("exportClientLaunch") {
    group = "build"
    description = "Records the client's launch command, so the age workshop can start a game."

    val runClasspath = objects.fileCollection().from(provider { tasks.getByName<JavaExec>("runClient").classpath })
    val launchFile = layout.buildDirectory.file("client-launch.txt")

    inputs.files(runClasspath)
    outputs.file(launchFile)
    dependsOn("configureLaunch")

    val runDirectory = file(CLIENT_RUN_DIR)

    doLast {
        val runClient = tasks.getByName<JavaExec>("runClient")
        val lines = buildList {
            add("workingDir\t${runDirectory.absolutePath}")
            add("mainClass\t${runClient.mainClass.get()}")
            val declaredDirectly = runClient.jvmArgs.orEmpty()
            val fromLoomsProvider = runClient.jvmArgumentProviders.flatMap { it.asArguments() }
            (declaredDirectly + fromLoomsProvider).forEach { add("jvmArg\t$it") }
            val programArguments = runClient.args.orEmpty() +
                runClient.argumentProviders.flatMap { it.asArguments() }
            programArguments.forEach { add("arg\t$it") }
            runClasspath.files.forEach { add("classpath\t${it.absolutePath}") }
        }
        launchFile.get().asFile.writeText(lines.joinToString("\n", postfix = "\n"))
    }
}

loom {
    // Create Fly puts interfaces of its own on vanilla's containers, and Loom would put them on the game the dev runs
    // start as well, which without Create installed has no such classes to load.
    interfaceInjection { enableDependencyInterfaceInjection = false }

    val aw = project(":common").file("src/main/resources/${modId}.accesswidener")
    if (aw.exists()) {
        accessWidenerPath.set(aw)
    }
    runs {
        named("client") {
            client()
            displayName = "Fabric Client"
            generateRunConfig = true
            runDirectory = layout.projectDirectory.dir("runs/client")
        }
        named("server") {
            server()
            displayName = "Fabric Server"
            generateRunConfig = true
            runDirectory = layout.projectDirectory.dir(SERVER_RUN_DIR)
        }
    }
}

// The dev client plays with the camera companion loaded: its own run is Ages and the Art and the companion together,
// in this project's game folder. `runClient` still runs Ages and the Art alone.
tasks.named("dev") {
    setDependsOn(listOf(":imaging:fabric:runClient"))
}
