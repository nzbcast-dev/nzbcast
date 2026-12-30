plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    `java-library`
}

kotlin { jvmToolchain(17) }

// nzbcast:server, so a frontend such as nzbcast-jellyfin can take it from a checkout of this one in a composite
// build and run it with runNzbcast.
group = "nzbcast"

dependencies {
    api(project(":api"))
    implementation(libs.usenet.ktor)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.server.html.builder)
    implementation(libs.ktor.server.status.pages)
    implementation(libs.ktor.server.websockets)
    implementation(libs.ktor.serialization.json)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.cio)
    implementation(libs.ktor.client.content.negotiation)
    api(libs.koin.ktor)
    implementation(libs.exposed.core)
    implementation(libs.exposed.jdbc)
    implementation(libs.sqlite.jdbc)
    implementation(libs.caffeine)
    implementation(libs.aedile.core)
    implementation(libs.logback.classic)
    implementation(libs.kotlin.logging)
    implementation(libs.qrcodegen)
    // InetAddressValidator uses none of these; other validators in the library might.
    implementation(libs.commons.validator) {
        exclude(group = "commons-beanutils", module = "commons-beanutils")
        exclude(group = "commons-digester", module = "commons-digester")
        exclude(group = "commons-collections", module = "commons-collections")
        exclude(group = "commons-logging", module = "commons-logging")
    }
    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.client.mock)
}
