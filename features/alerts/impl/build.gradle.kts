plugins {
    alias(libs.plugins.valo.android.feature.impl)
    alias(libs.plugins.valo.android.screenshots)
}

android {
    namespace = "com.manikant.valo.feature.alerts.impl"

    testOptions {
        // Robolectric needs the merged resources for the inbox's Compose tests and the notifier's texts.
        unitTests.isIncludeAndroidResources = true
    }
}

// Alerts are worked out from :core:data's pipeline (the ledger, the engines and the live messages'
// traces) and its pack safety (the scam helpline). Daily checks run on WorkManager.
dependencies {
    implementation(projects.features.alerts.api)
    // The monthly review's notification opens Home's review screen.
    implementation(projects.features.home.api)
    implementation(projects.core.data)
    implementation(projects.core.datastore)
    implementation(projects.core.ui)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.activity.compose)
    implementation(libs.koin.android)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.robolectric)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
