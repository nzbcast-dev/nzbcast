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

// Builds the app, then copies it to the box with deploy.sh: ./gradlew :app:deploy -Phost=user@host
tasks.register<Exec>("deploy") {
    group = "distribution"
    description = "Builds the app and deploys it to the box with deploy.sh (-Phost=user@host)."
    dependsOn(tasks.installDist)
    workingDir = rootDir
    environment("SKIP_BUILD", "1")
    commandLine(listOfNotNull("./deploy.sh", providers.gradleProperty("host").orNull))
}
