plugins {
    alias(libs.plugins.valo.android.feature.impl)
    alias(libs.plugins.valo.android.screenshots)
}

android {
    namespace = "com.manikant.valo.feature.home.impl"

    testOptions {
        // Robolectric needs the merged resources for Home's Compose tests.
        unitTests.isIncludeAndroidResources = true
    }
}

// Home reads the money map through :core:data's interfaces (PROJECT §13) and draws it with
// :core:ui's money components.
dependencies {
    implementation(projects.features.home.api)
    // The onboarding tour points at Home's cards (TourTarget).
    implementation(projects.features.onboarding.api)
    implementation(projects.core.data)
    implementation(projects.core.datastore)
    implementation(projects.core.ui)
    implementation(libs.androidx.activity.compose)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.robolectric)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
