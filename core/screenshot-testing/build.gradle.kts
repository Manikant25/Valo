plugins {
    alias(libs.plugins.valo.android.library)
    alias(libs.plugins.valo.android.compose)
}

android {
    namespace = "com.manikant.valo.core.screenshottesting"
}

// Test support only: modules with `valo.android.screenshots` use it as a testImplementation, and
// nothing in an APK depends on it. It hands them Roborazzi, Robolectric and the preview scanner.
dependencies {
    api(libs.roborazzi)
    api(libs.composable.preview.scanner)
    api(libs.robolectric)
    api(libs.junit)
    api(libs.androidx.junit)
    api(platform(libs.androidx.compose.bom))
    api(libs.androidx.compose.ui.test.junit4)
    implementation(libs.androidx.compose.foundation)
}
