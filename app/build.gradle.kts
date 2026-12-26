plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.detekt)
    application
}

kotlin {
    jvmToolchain(17)
    compilerOptions { allWarningsAsErrors = true }
}

detekt {
    config.setFrom(rootProject.file("detekt.yml"))
}

// Named server, so it installs where the server always has: ~/nzbcast/server on the box, /opt/nzbcast/server with
// install.sh, both started as bin/server.
application {
    mainClass = "nzbcast.app.MainKt"
    applicationName = "server"
}

dependencies {
    implementation(project(":server"))
    implementation(project(":jellyfin"))
    detektPlugins(project(":lint-rules"))
}
