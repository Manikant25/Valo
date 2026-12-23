plugins {
    alias(libs.plugins.valo.android.feature.api)
}

android {
    namespace = "com.manikant.valo.feature.onboarding.api"
}

dependencies {
    api(libs.kotlinx.coroutines.core)
}
