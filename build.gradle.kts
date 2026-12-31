plugins {
    id("com.diffplug.spotless") version "8.3.0"
    id("com.android.application") version "8.13.2" apply false
    kotlin("android") version "2.2.21" apply false
    kotlin("jvm") version "2.2.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.21" apply false
    id("com.google.devtools.ksp") version "2.2.21-2.0.4" apply false
}

spotless {
    kotlin {
        target("app/src/**/*.kt")
        ktlint("1.8.0")
    }
    kotlinGradle {
        target("*.gradle.kts", "app/*.gradle.kts")
        ktlint("1.8.0")
    }
}

// Detekt 1.23.8 uses Kotlin 2.0.21; isolate its CLI from the Android/Kotlin 2.2 toolchain.
val detektCli by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}
dependencies {
    detektCli("io.gitlab.arturbosch.detekt:detekt-cli:1.23.8:all")
}
tasks.register<JavaExec>("detekt") {
    group = "verification"
    description = "Analyze hand-written Kotlin sources (source-only Detekt)."
    classpath = detektCli
    mainClass.set("io.gitlab.arturbosch.detekt.cli.Main")
    args(
        "--input", "app/src",
        "--build-upon-default-config",
        "--config", "config/detekt.yml",
        "--baseline", "config/detekt-baseline.xml",
        "--max-issues", "0"
    )
}
