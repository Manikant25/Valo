plugins {
    alias(libs.plugins.valo.android.feature.api)
}

android {
    namespace = "com.manikant.valo.feature.alerts.api"
}

dependencies {
    api(libs.kotlinx.coroutines.core)
}
