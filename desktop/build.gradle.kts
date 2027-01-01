import org.jetbrains.compose.desktop.application.dsl.TargetFormat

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
val windowsIcon = layout.projectDirectory.file("icons/nzbcast.ico")
val oldestMacOs = "12.0"

// The plugin copies the folder named after the system that is building ("macos", "windows") into the app.
val appResources = layout.buildDirectory.dir("app-resources")

val packagedApp = layout.buildDirectory.dir(
    if (operatingSystem == "macos") {
        "compose/binaries/main/app/$appName.app"
    } else {
        "compose/binaries/main/app/$appName"
    },
)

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
            targetFormats(TargetFormat.Msi)
            packageName = appName
            vendor = appName
            // The release workflow passes the tag's version. macOS refuses one that starts with 0.
            packageVersion = providers.gradleProperty("releaseVersion").getOrElse("1.0.0")

            // What the server's libraries use of Java beyond java.base and java.desktop, from suggestRuntimeModules.
            modules(
                "java.management",
                "java.naming",
                "java.net.http",
                "java.sql",
                "jdk.crypto.ec",
                "jdk.unsupported",
            )

            appResourcesRootDir = appResources

            macOS {
                minimumSystemVersion = oldestMacOs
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

            windows {
                menu = true
                menuGroup = appName
                perUserInstall = true
                // Keep the install folder separate from %LOCALAPPDATA%\nzbcast, which holds library.db and logs.
                installationPath = "Programs\\$appName"
                // Fixed across versions so installing a newer .msi upgrades in place instead of creating a duplicate.
                upgradeUuid = "c3d9b8f2-7a41-4e6c-9b25-8f4e2a1d6c03"
                iconFile = windowsIcon
            }
        }
    }
}

if (operatingSystem == "macos" || operatingSystem == "windows") {
    // Kept in Gradle's build cache, so a clean build does not download and compile FFmpeg again.
    val buildFfprobe = tasks.register<Exec>("buildFfprobe") {
        description = "Builds the ffprobe that comes with the app from FFmpeg's source."

        val scriptName = if (operatingSystem == "macos") "build-ffprobe.sh" else "build-ffprobe-windows.sh"
        val script = layout.projectDirectory.file("ffprobe/$scriptName")
        val outputFolder = appResources.get().dir("$operatingSystem/ffmpeg").asFile

        inputs.file(script).withPathSensitivity(PathSensitivity.NONE)
        inputs.property("operatingSystem", operatingSystem)
        inputs.property("architecture", architecture)
        if (operatingSystem == "macos") {
            inputs.property("oldestMacOs", oldestMacOs)
        }
        outputs.dir(outputFolder)
        outputs.cacheIf { true }

        // Relative paths, so that the cached result also fits another checkout.
        val relativeScript = script.asFile.relativeTo(projectDir).invariantSeparatorsPath
        val relativeOutput = outputFolder.relativeTo(projectDir).invariantSeparatorsPath

        if (operatingSystem == "macos") {
            commandLine(
                relativeScript,
                oldestMacOs,
                relativeOutput,
            )
        } else {
            val defaultMsys2Bash = File("C:/msys64/usr/bin/bash.exe")
            val bash = providers.gradleProperty("msys2Bash").orNull
                ?: defaultMsys2Bash.takeIf { it.isFile }?.path
                ?: "bash"

            commandLine(
                bash,
                relativeScript,
                relativeOutput,
            )
        }
    }

    // The plugin adds its tasks only after this file has been read.
    afterEvaluate {
        tasks.named("prepareAppResources") { dependsOn(buildFfprobe) }

        // The plugin does not declare the resources as an input, so the app would keep an old ffprobe.
        tasks.matching { it.name == "createDistributableImpl" || it.name == "packageMsi" }.configureEach {
            inputs.files(buildFfprobe)
        }

        if (operatingSystem == "macos") {
            // The step of createDistributable that copies the resources into the app.
            tasks.named("createDistributableImpl") {
                val ffprobe = packagedApp.map { it.file("Contents/app/resources/ffmpeg/ffprobe") }

                // The plugin copies resources without their permission to run.
                doLast {
                    val madeExecutable = ffprobe.get().asFile.setExecutable(
                        /* executable = */ true,
                        /* ownerOnly = */ false,
                    )
                    check(madeExecutable) { "Could not make ffprobe executable" }
                }
            }
        }
    }
}

// Tests the packaged app itself, so it is not part of check: packaging takes long and depends on the host OS.
val packagedAppTestClass = "nzbcast.desktop.PackagedAppTest"

tasks.test { filter.excludeTestsMatching(packagedAppTestClass) }

val packagedTest = tasks.register<Test>("packagedTest") {
    group = "verification"
    description = "Tests the packaged app: its ffprobe reads a stream, and its Mac signature is valid."
    dependsOn("createDistributable")

    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    filter.includeTestsMatching(packagedAppTestClass)

    doNotTrackState("Gradle would skip this after a change to a file's permissions, which it does not see.")
    systemProperty("nzbcast.packaged-app", packagedApp.get().asFile.path)
}

// In place of the plugin's packageDmg, whose window comes out without the Applications folder: it scripts Finder, which
// fails on macOS 26. dmgbuild writes the same layout without Finder.
tasks.register<Exec>("packageInstaller") {
    group = "distribution"
    description = "Builds the macOS installer: a disk image with the app to drag to Applications. Needs a Mac and uv."
    dependsOn(packagedTest)

    val settings = layout.projectDirectory.file("dmg-settings.py")
    val installer = layout.buildDirectory.file("installer/$appName.dmg")

    inputs.dir(packagedApp)
    inputs.files(settings, macIcon)
    outputs.file(installer)

    commandLine(
        "uvx",
        "dmgbuild@${libs.versions.dmgbuild.get()}",
        "--settings",
        settings,
        "-D",
        "app=${packagedApp.get()}",
        "-D",
        "icon=$macIcon",
        appName,
        installer.get(),
    )
}
