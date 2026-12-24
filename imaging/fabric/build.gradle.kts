plugins {
    id("multiloader-loader")
    alias(libs.plugins.loom)
}

val modId = project.property("modId") as String

dependencies {
    minecraft(libs.minecraft)
    implementation(libs.fabricLoader)
    implementation(libs.fabricApi)
    implementation(libs.flk)

    // Ages and the Art, compiled against and run beside. Its jar carries Ephemeris and the config port with it.
    implementation(project(":fabric"))

    // The config port's API, for the companion's own server settings; Ages and the Art's jar brings the port itself.
    compileOnly(libs.forgeConfigApiPort.fabric)

    // Mod Menu and Cloth Config on this run too, since `:fabric:dev` plays through it: a dev-only dependency of Ages
    // and the Art's own run is not carried to a project depending on it. Never in the jar.
    localRuntime(libs.modmenu)
    localRuntime(libs.clothConfig.fabric)

    // The other companion, so `:fabric:dev` plays with both. Only on this project's runs: neither companion is compiled
    // against the other, and a player may have either alone.
    localRuntime(project(":locomotion:fabric"))
}

loom {
    // Loom would otherwise read Ages and the Art's widener off its unprocessed `fabric.mod.json`, where the name is
    // still a template. Its widener is the loader's to apply at runtime, as any dependency mod's is.
    enableTransitiveAccessWideners = false
    val aw = project(":imaging:common").file("src/main/resources/$modId.accesswidener")
    if (aw.exists()) {
        accessWidenerPath.set(aw)
    }
    runs {
        named("client") {
            client()
            displayName = "Fabric Client (with companions)"
            // Ages and the Art's own game folder, so `:fabric:dev`, which runs this, plays the same worlds.
            runDirectory = rootProject.layout.projectDirectory.dir("fabric/runs/client")
        }
        named("server") {
            server()
            displayName = "Fabric Server (with companions)"
            runDirectory = layout.projectDirectory.dir("runs/server")
        }
    }
}
