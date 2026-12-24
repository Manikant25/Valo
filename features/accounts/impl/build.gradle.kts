plugins {
    alias(libs.plugins.valo.android.feature.impl)
    alias(libs.plugins.valo.android.screenshots)
}

android {
    namespace = "com.manikant.valo.feature.accounts.impl"

    testOptions {
        // Robolectric needs the merged resources for the Compose tests.
        unitTests.isIncludeAndroidResources = true
    }
}

// Accounts reads the instruments and records the user's decisions through :core:data's
// interfaces (PROJECT §13), and draws amounts with :core:ui's money components.
dependencies {
    implementation(projects.features.accounts.api)
    implementation(projects.core.data)
    implementation(projects.core.ui)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.robolectric)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
