import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

kotlin {
    jvmToolchain(25)
    compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_25 }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.compose.ui)
    implementation(libs.coroutines.swing)
}

val demoPackage = providers.gradleProperty("hanppieDemo").orNull == "true"

compose.desktop {
    application {
        mainClass = "cn.elonzh.hanppie.desktop.MainKt"
        jvmArgs("--enable-native-access=ALL-UNNAMED")
        if (demoPackage) jvmArgs("-Dhanppie.demo=showcase")
        if (System.getProperty("os.name").startsWith("Mac")) {
            jvmArgs("-Xdock:name=Hanppie")
        }
        nativeDistributions {
            appResourcesRootDir.set(rootProject.layout.buildDirectory.dir("desktop-resources"))
            modules("jdk.unsupported")
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = if (demoPackage) "Hanppie Demo" else "Hanppie"
            packageVersion = project.version.toString()
            description = "DJI RoboMaster Console"
            vendor = "Hanppie"
            windows { iconFile.set(project.file("src/main/resources/icons/hanppie.ico")) }
            linux { iconFile.set(project.file("src/main/resources/icons/hanppie.png")) }
            macOS {
                bundleID = if (demoPackage) "cn.elonzh.hanppie.desktop.demo" else "cn.elonzh.hanppie.desktop"
                iconFile.set(project.file("src/main/resources/icons/hanppie.icns"))
                if (!demoPackage) infoPlist {
                    extraKeysRawXml = """
                        <key>NSLocalNetworkUsageDescription</key>
                        <string>Hanppie uses the local network to discover and connect to RoboMaster robots.</string>
                    """.trimIndent()
                }
            }
        }
    }
}

tasks.matching { it.name == "prepareAppResources" }.configureEach {
    dependsOn(rootProject.tasks.named("prepareDesktopFfmpeg"))
}

// IDE-injected hotRun tasks also extend JavaExec, but do not inherit Compose's run JVM arguments.
tasks.withType<JavaExec>().configureEach {
    dependsOn(rootProject.tasks.named("prepareDesktopFfmpeg"))
    systemProperty(
        "compose.application.resources.dir",
        rootProject.layout.buildDirectory.dir("desktop-resources/common").get().asFile.absolutePath
    )
}

// Compose copies app resources without their Unix executable bits. Verify the application image
// before Compose's installer tasks package it into DMG, MSI, or DEB distributions.
tasks.withType<AbstractJPackageTask>().configureEach {
    if (targetFormat == TargetFormat.AppImage) {
        doLast {
            val executableName = if (System.getProperty("os.name").startsWith("Windows")) "ffmpeg.exe" else "ffmpeg"
            val executable = destinationDir.get().asFile.walkTopDown().single {
                it.isFile && it.name == executableName && it.parentFile.name == "ffmpeg"
            }
            check(executable.setExecutable(true, false)) { "Cannot make bundled FFmpeg executable: $executable" }
            val builder = ProcessBuilder(executable.absolutePath, "-version")
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD)
            builder.environment()["PATH"] = ""
            val process = builder.start()
            try {
                check(process.waitFor(10, TimeUnit.SECONDS) && process.exitValue() == 0) {
                    "Packaged FFmpeg cannot run without system dependencies: $executable"
                }
            } finally {
                if (process.isAlive) process.destroyForcibly().waitFor()
            }
        }
    }
}
