plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.detekt)
    `java-library`
}

kotlin {
    jvmToolchain(17)
    compilerOptions { allWarningsAsErrors = true }
}

// Style and package rules, listed in detekt.yml; ./gradlew check runs them.
detekt {
    config.setFrom(rootProject.file("detekt.yml"))
}

dependencies {
    implementation(project(":api"))
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.websockets)
    implementation(libs.serialization.json)
    testImplementation(kotlin("test"))
    detektPlugins(project(":lint-rules"))
}
