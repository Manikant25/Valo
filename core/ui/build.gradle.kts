plugins {
    alias(libs.plugins.valo.android.library)
    alias(libs.plugins.valo.android.compose)
    alias(libs.plugins.valo.android.screenshots)
}

android {
    namespace = "com.manikant.valo.core.ui"
}

// Money-aware UI (PROJECT.md §13): binds :core:common's money types to design-system components.
dependencies {
    api(projects.core.common)
    api(projects.core.designsystem)
    // D-05: FileProvider for the shared chart image.
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.compose.material3.adaptive)
    implementation(libs.androidx.compose.material3.adaptive.layout)
    implementation(libs.androidx.compose.material3.adaptive.navigation)
}
