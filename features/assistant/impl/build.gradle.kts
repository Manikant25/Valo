plugins {
    alias(libs.plugins.valo.android.feature.impl)
    alias(libs.plugins.valo.android.screenshots)
}

android {
    namespace = "com.manikant.valo.feature.assistant.impl"

    testOptions {
        // Robolectric needs the merged resources for the chat's Compose tests.
        unitTests.isIncludeAndroidResources = true
    }
}

// The chat asks :core:data's AssistantRuntime (PROJECT §13: features use ai:assistant through
// interfaces), reads the user's numbering style from :core:ui, and listens with :core:data's
// on-device VoiceInput.
dependencies {
    implementation(projects.features.assistant.api)
    implementation(projects.core.data)
    implementation(projects.core.ui)
    implementation(libs.kotlinx.serialization.json)
    // The microphone permission prompt for voice questions.
    implementation(libs.androidx.activity.compose)
    // Frees the model when the whole app goes to the background.
    implementation(libs.androidx.lifecycle.process)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.robolectric)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
