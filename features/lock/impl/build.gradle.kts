plugins {
    alias(libs.plugins.valo.android.feature.impl)
    alias(libs.plugins.valo.android.screenshots)
}

android {
    namespace = "com.manikant.valo.feature.lock.impl"

    testOptions {
        // Robolectric needs the merged resources for the lock screen's Compose tests.
        unitTests.isIncludeAndroidResources = true
    }
}

// The lock reads and writes its settings in :core:datastore, asks BiometricPrompt (biometrics or
// the device's screen lock, never a PIN of its own) and watches the whole app go to the background.
dependencies {
    implementation(projects.features.lock.api)
    implementation(projects.core.datastore)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.biometric.compose)
    implementation(libs.androidx.lifecycle.process)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.robolectric)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
