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
    api(libs.koin.ktor)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.websockets)
    implementation(libs.serialization.json)
    implementation(libs.caffeine)
    implementation(libs.kotlin.logging)
    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.client.mock)
    detektPlugins(project(":lint-rules"))
}
