plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose)
    alias(libs.plugins.detekt)
}

kotlin {
    jvmToolchain(17)
    compilerOptions { allWarningsAsErrors = true }
}

detekt {
    config.setFrom(rootProject.file("detekt.yml"))
}

// Compose UI draws with a native library, and the installer holds only the one for the system that builds it.
// The plugin's own shortcut for this, compose.desktop.currentOs, is deprecated.
val operatingSystem = System.getProperty("os.name").lowercase().let { name ->
    when {
        name.startsWith("mac") -> "macos"
        name.startsWith("windows") -> "windows"
        else -> "linux"
    }
}
val architecture = if (System.getProperty("os.arch") == "aarch64") "arm64" else "x64"
val composeVersion = libs.versions.compose.get()

val appName = "NzbCast"
val macIcon = layout.projectDirectory.file("icons/nzbcast.icns")

dependencies {
    implementation(project(":app"))
    implementation(project(":server"))
    implementation("org.jetbrains.compose.desktop:desktop-jvm-$operatingSystem-$architecture:$composeVersion")
    implementation(libs.compose.resources)
    implementation(libs.kotlin.logging)
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
    detektPlugins(project(":lint-rules"))
}

compose.resources {
    packageOfResClass = "nzbcast.desktop.resources"
}

compose.desktop {
    application {
        mainClass = "nzbcast.desktop.MainKt"

        // macOS recolors the menu bar icon to suit a light or dark menu bar.
        jvmArgs("-Dapple.awt.enableTemplateImages=true")

        nativeDistributions {
            packageName = appName
            // macOS refuses a version that starts with 0.
            packageVersion = "1.0.0"

            // What the server's libraries use of Java beyond java.base and java.desktop, from suggestRuntimeModules.
            modules(
                "java.management",
                "java.naming",
                "java.net.http",
                "java.sql",
                "jdk.crypto.ec",
                "jdk.unsupported",
            )

            macOS {
                bundleID = "nzbcast.desktop"
                iconFile = macIcon
                // A menu bar app: no Dock icon and no window. macOS slows such apps down when nobody uses them
                // (App Nap), which could stall a stream to another device.
                infoPlist {
                    extraKeysRawXml = """
                        <key>LSUIElement</key><true/>
                        <key>NSAppSleepDisabled</key><true/>
                    """.trimIndent()
                }
            }
        }
    }
}

// In place of the plugin's packageDmg, whose window comes out without the Applications folder: it scripts Finder, which
// fails on macOS 26. dmgbuild writes the same layout without Finder.
tasks.register<Exec>("packageInstaller") {
    group = "distribution"
    description = "Builds the macOS installer: a disk image with the app to drag to Applications. Needs a Mac and uv."
    dependsOn("createDistributable")

    val app = layout.buildDirectory.dir("compose/binaries/main/app/$appName.app")
    val settings = layout.projectDirectory.file("dmg-settings.py")
    val installer = layout.buildDirectory.file("installer/$appName.dmg")

    inputs.dir(app)
    inputs.files(settings, macIcon)
    outputs.file(installer)

    commandLine(
        "uvx",
        "dmgbuild@${libs.versions.dmgbuild.get()}",
        "--settings",
        settings,
        "-D",
        "app=${app.get()}",
        "-D",
        "icon=$macIcon",
        appName,
        installer.get(),
    )
}
