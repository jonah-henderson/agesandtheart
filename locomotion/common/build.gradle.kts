import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi

plugins {
    id("multiloader-common")
    alias(libs.plugins.moddev)
    alias(libs.plugins.powerAssert)
}

/** As in Ages and the Art's own `common`: a failed check in the tests draws what each part of it was. */
@OptIn(ExperimentalKotlinGradlePluginApi::class)
powerAssert {
    functions = listOf("kotlin.check")
    includedSourceSets = listOf("test")
}

neoForge {
    neoFormVersion = libs.versions.neoForm.get()
    val at = file("src/main/resources/META-INF/accesstransformer.cfg")
    if (at.exists()) {
        accessTransformers.from(at.absolutePath)
    }
}

configurations {
    create("commonJava") {
        isCanBeResolved = false
        isCanBeConsumed = true
    }
    create("commonKotlin") {
        isCanBeResolved = false
        isCanBeConsumed = true
    }
    create("commonResources") {
        isCanBeResolved = false
        isCanBeConsumed = true
    }
}

dependencies {
    // Ages and the Art, which this is a companion to. `compileOnly` because it ships as its own mod; a runtime
    // configuration here would compile a second copy of it into this one.
    compileOnly(project(":common")) {
        capabilities { requireCapability("co.voik.agesandtheart:agesandtheart") }
    }
    compileOnly(libs.mixin)
    // The config spec's classes, as Ages and the Art's `common` takes them (see there for the artifact and why).
    compileOnly(libs.forgeConfigApiPort.fabric) { isTransitive = false }

    testImplementation(libs.kotestRunner)
    testImplementation(libs.kotestAssertions)
}

// Minecraft arrives compile-only under ModDevGradle, and the checks run against its vectors.
sourceSets.test {
    val main = sourceSets.main.get()
    compileClasspath += main.compileClasspath + main.output
    runtimeClasspath += main.compileClasspath + main.output
}

tasks.test { useJUnitPlatform() }

artifacts {
    add("commonJava", sourceSets.main.get().java.sourceDirectories.singleFile)
    add("commonKotlin", sourceSets.main.get().kotlin.sourceDirectories.filter { it.name == "kotlin" }.singleFile)
    add("commonResources", sourceSets.main.get().resources.sourceDirectories.singleFile)
}
