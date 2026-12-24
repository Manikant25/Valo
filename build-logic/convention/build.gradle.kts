plugins {
    `kotlin-dsl`
    alias(libs.plugins.detekt)
}

group = "com.manikant.valo.buildlogic"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// The convention plugins can't apply themselves here, so detekt is set up directly
// (same config as the app modules). Spotless covers build-logic from the root project.
detekt {
    buildUponDefaultConfig = true
    config.setFrom(rootDir.resolve("../config/detekt/detekt.yml"))
}

dependencies {
    compileOnly(libs.android.gradlePlugin)
    compileOnly(libs.kotlin.gradlePlugin)
    compileOnly(libs.compose.gradlePlugin)
    compileOnly(libs.spotless.gradlePlugin)
    compileOnly(libs.detekt.gradlePlugin)
    compileOnly(libs.ksp.gradlePlugin)
    compileOnly(libs.room.gradlePlugin)

    testImplementation(libs.junit)
}

gradlePlugin {
    plugins {
        register("androidApplication") {
            id = libs.plugins.valo.android.application.get().pluginId
            implementationClass = "AndroidApplicationConventionPlugin"
        }
        register("androidLibrary") {
            id = libs.plugins.valo.android.library.get().pluginId
            implementationClass = "AndroidLibraryConventionPlugin"
        }
        register("androidCompose") {
            id = libs.plugins.valo.android.compose.get().pluginId
            implementationClass = "AndroidComposeConventionPlugin"
        }
        register("androidFeatureApi") {
            id = libs.plugins.valo.android.feature.api.get().pluginId
            implementationClass = "AndroidFeatureApiConventionPlugin"
        }
        register("androidTest") {
            id = libs.plugins.valo.android.test.get().pluginId
            implementationClass = "AndroidTestConventionPlugin"
        }
        register("androidFeatureImpl") {
            id = libs.plugins.valo.android.feature.impl.get().pluginId
            implementationClass = "AndroidFeatureImplConventionPlugin"
        }
        register("androidRoom") {
            id = libs.plugins.valo.android.room.get().pluginId
            implementationClass = "AndroidRoomConventionPlugin"
        }
        register("androidScreenshots") {
            id = libs.plugins.valo.android.screenshots.get().pluginId
            implementationClass = "AndroidScreenshotsConventionPlugin"
        }
        register("jvmLibrary") {
            id = libs.plugins.valo.jvm.library.get().pluginId
            implementationClass = "JvmLibraryConventionPlugin"
        }
        register("root") {
            id = libs.plugins.valo.root.get().pluginId
            implementationClass = "RootConventionPlugin"
        }
    }
}
