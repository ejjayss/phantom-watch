plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.kmp.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.google.services) apply false
    alias(libs.plugins.firebase.crashlytics) apply false
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.compose) apply false
    alias(libs.plugins.sonarqube)
}

sonar {
    properties {
        property("sonar.projectKey", "ejjayss_phantom-watch")
        property("sonar.organization", "ejjayss")
        property("sonar.exclusions", "**/build/**,**/web/**,**/node_modules/**,backend/supabase/migrations/**,**/generated/**")
        property("sonar.coverage.exclusions", "**/*Test*.java,**/*Test*.kt,**/test/**,**/androidTest/**")
    }
}

subprojects {
    apply(plugin = "org.sonarqube")
    val reportPath = when (name) {
        "app" -> layout.buildDirectory.file("reports/coverage/test/debug/report.xml").get().asFile.absolutePath
        "shared" -> layout.buildDirectory.file("reports/jacoco/jacocoHostTestReport/jacocoHostTestReport.xml").get().asFile.absolutePath
        else -> null
    }
    if (reportPath != null) {
        extensions.configure<org.sonarqube.gradle.SonarExtension> {
            properties {
                property("sonar.coverage.jacoco.xmlReportPaths", reportPath)
            }
        }
    }
}
