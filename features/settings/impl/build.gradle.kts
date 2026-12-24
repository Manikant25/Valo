plugins {
    alias(libs.plugins.valo.android.feature.impl)
    alias(libs.plugins.valo.android.screenshots)
}

android {
    namespace = "com.manikant.valo.feature.settings.impl"

    testOptions {
        // Robolectric needs the merged resources for Send feedback's Compose test.
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation(projects.features.settings.api)
    // T-10: the lock feature's re-authentication before Restore and Delete everything.
    implementation(projects.features.lock.api)
    // T-05 Valo's brain: the model download and device gate (#46).
    implementation(projects.ai.modelstore)
    // Your data (T-07): the backup, export and wipe through :core:data (PROJECT §13).
    implementation(projects.core.data)
    // Send feedback: the saved "looks wrong" reports and their labels.
    implementation(projects.core.datastore)
    implementation(projects.core.ui)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.kotlinx.serialization.json)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.robolectric)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
