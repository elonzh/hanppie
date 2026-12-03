plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp)
}

kotlin {
    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }
    jvm("desktop")
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.compilations.getByName("main").cinterops.create("robotPlatform") {
            definitionFile.set(project.file("src/nativeInterop/cinterop/robotPlatform.def"))
        }
    }
    android {
        namespace = "cn.elonzh.hanppie.robot"
        compileSdk { version = release(37) { minorApiLevel = 1 } }
        buildToolsVersion = "36.1.0"
        minSdk = 26
    }
    jvmToolchain(21)
    applyDefaultHierarchyTemplate()
    sourceSets {
        val jvmSharedMain = create("jvmSharedMain") {
            dependsOn(commonMain.get())
            dependencies { implementation(libs.commons.net) }
        }
        named("desktopMain") { dependsOn(jvmSharedMain) }
        named("androidMain") { dependsOn(jvmSharedMain) }
        commonMain.dependencies {
            implementation(libs.coroutines.core)
            implementation(libs.kotlinx.io.core)
            implementation(libs.kotlinx.datetime)
            implementation(libs.xmlutil.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
