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
    // T-05 Valo's brain: the model download and device gate (#46).
    implementation(projects.ai.modelstore)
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
