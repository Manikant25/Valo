plugins {
    alias(libs.plugins.valo.android.library)
    alias(libs.plugins.valo.android.compose)
}

android {
    namespace = "com.manikant.valo.core.designsystem"
}

dependencies {
    api(libs.androidx.compose.foundation)
    api(libs.androidx.compose.material3)
    api(libs.androidx.compose.ui)
    api(libs.androidx.compose.ui.graphics)
    api(libs.androidx.compose.ui.text)
    implementation(libs.androidx.core.ktx)
}
