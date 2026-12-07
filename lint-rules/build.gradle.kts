import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

// Valo's custom Android Lint checks. Every Android module gets them through `lintChecks`
// in the convention plugins.
plugins {
    alias(libs.plugins.valo.jvm.library)
}

kotlin {
    compilerOptions {
        // Lint loads these checks next to its own Kotlin stdlib (2.2 for lint 32.5), so don't
        // call stdlib APIs newer than that.
        apiVersion = KotlinVersion.KOTLIN_2_2
        languageVersion = KotlinVersion.KOTLIN_2_2
    }
}

dependencies {
    compileOnly(libs.lint.api)
    testImplementation(libs.lint.api)
    testImplementation(libs.lint.tests)
}
