plugins {
    alias(libs.plugins.valo.android.feature.impl)
    alias(libs.plugins.valo.android.screenshots)
}

android {
    namespace = "com.manikant.valo.feature.onboarding.impl"

    testOptions {
        // Robolectric needs the merged resources for the screens' Compose tests.
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation(projects.features.onboarding.api)
    // Moving phones: a backup restore (D-03) tells onboarding before the app restarts.
    implementation(projects.features.settings.api)
    // O-13: the per-type alert switches, the same ones as Alerts settings.
    implementation(projects.features.alerts.api)
    implementation(projects.core.data)
    implementation(projects.core.datastore)
    implementation(projects.core.ui)
    // O-05 starts the download or Valo Lite through Valo's brain's store (#46).
    implementation(projects.ai.modelstore)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.android)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.robolectric)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
