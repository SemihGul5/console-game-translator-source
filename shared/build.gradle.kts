import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework

// Engine logic shared by Android and iOS (docs/ios/README.md, "Kotlin Multiplatform").
// Files moved here keep their package; Android behaviour must not change.
plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.library")
}

// Test fixtures: shared/src/commonTest/resources and the app's bundled assets (the OCR correction table).
val testResources = listOf(
    layout.projectDirectory.dir("src/commonTest/resources"),
    layout.projectDirectory.dir("../android/app/src/main/assets"),
)

val iosTestResourceDir by tasks.registering {
    val paths = testResources.map { it.asFile.normalize().absolutePath.replace('\\', '/') }
    val output = layout.buildDirectory.dir("generated/iosTestResourceDir")
    inputs.property("paths", paths)
    outputs.dir(output)
    doLast {
        val file = output.get().file("TestResourceDir.kt").asFile
        file.parentFile.mkdirs()
        val list = paths.joinToString(", ") { "\"$it\"" }
        file.writeText("package com.abrebostudio.consolegametranslator\n\ninternal val TEST_RESOURCE_DIRS = listOf($list)\n")
    }
}

kotlin {
    androidTarget {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    val xcframework = XCFramework("Shared")
    // iosArm64: iPhone/iPad. iosX64: runs the common tests in this Mac's simulator.
    listOf(iosArm64(), iosX64()).forEach { target ->
        target.binaries.framework {
            baseName = "Shared"
            isStatic = true
            xcframework.add(this)
        }
    }
    compilerOptions {
        freeCompilerArgs.addAll("-opt-in=kotlin.ExperimentalUnsignedTypes", "-Xexpect-actual-classes")
    }
    sourceSets {
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        // Test fixtures: on Android from the test classpath (android block below); the iOS simulator test reads
        // them from this Mac's disk at the paths generated above.
        iosTest {
            kotlin.srcDir(iosTestResourceDir)
        }
        androidUnitTest.dependencies {
            // org.json is an Android framework class (JsonTree.android.kt); unit tests need a real one, as in :app.
            implementation("org.json:json:20240303")
        }
        androidMain.dependencies {
            // GameTranslationMemory reads packs with Gson on Android, as before the move (same version as :app).
            implementation("com.google.code.gson:gson:2.11.0")
        }
    }
}

android {
    namespace = "com.abrebostudio.consolegametranslator.shared"
    compileSdk = 36
    defaultConfig { minSdk = 24 }
    testResources.forEach { sourceSets.getByName("test").resources.srcDir(it) }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// Ekran yazıları test tezgâhı (tool/screen_text_lab/run.sh): ScreenTextLab yalnız bu özelliklerle bir şey yapar.
tasks.withType<Test>().configureEach {
    listOf("screenTextLab", "screenTextLabOcr", "screenTextLabOut", "screenTextLabDict", "screenTextLabAreas",
        "screenTextLabPhone", "screenTextLabMoving", "screenTextLabPack", "screenTextLabTarget").forEach { name ->
        providers.gradleProperty(name).orNull?.let { value ->
            systemProperty(name, value)
            outputs.upToDateWhen { false }
        }
    }
    systemProperty("java.awt.headless", "true")
    // GTA 6's pack takes several hundred MB in memory.
    if (providers.gradleProperty("screenTextLabPack").isPresent) maxHeapSize = "4g"
}
