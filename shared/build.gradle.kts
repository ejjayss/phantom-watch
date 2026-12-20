import org.gradle.testing.jacoco.tasks.JacocoReport

val compileSdkVersion = project.findProperty("compileSdk")?.toString()?.toIntOrNull() ?: 37

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.compose)
    alias(libs.plugins.kotlin.compose)
    jacoco
}

kotlin {
    androidLibrary {
        namespace = "dev.phantomwatch.shared"
        compileSdk = compileSdkVersion
        minSdk = 26
        // compose resources ship as assets, AGP 9 KMP library drops them without this
        androidResources.enable = true
        withHostTest {}
    }
    wasmJs {
        browser()
        binaries.executable()
    }
    sourceSets {
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation(compose.components.resources)
            implementation(libs.coil.compose)
            implementation(libs.kyant.backdrop)
            implementation(libs.kyant.shapes)
            implementation(libs.reorderable)
            implementation(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        wasmJsMain.dependencies {
            implementation(libs.coil.network.ktor3)
            implementation(libs.ktor.client.js)
        }
        androidMain.dependencies {
            implementation(libs.okhttp)
            implementation(libs.androidx.activity.compose)
            implementation(libs.androidx.lifecycle.runtime.compose)
            implementation(libs.lottie.compose)
        }
    }
}

compose.resources {
    publicResClass = true
    packageOfResClass = "dev.phantomwatch.res"
}

// KMP library has no unit coverage toggle, so jacoco instruments the host
// test task directly and this report feeds sonar alongside the app one
tasks.register<JacocoReport>("jacocoHostTestReport") {
    dependsOn("testAndroidHostTest")
    reports {
        xml.required.set(true)
        html.required.set(false)
        csv.required.set(false)
    }
    executionData.setFrom(fileTree(layout.buildDirectory) { include("jacoco/testAndroidHostTest.exec") })
    sourceDirectories.setFrom(files("src/commonMain/kotlin", "src/androidMain/kotlin"))
    classDirectories.setFrom(
        fileTree("build/classes/kotlin/android/main") {
            exclude("**/R.class", "**/R\$*.class", "**/BuildConfig.class")
        },
    )
}
