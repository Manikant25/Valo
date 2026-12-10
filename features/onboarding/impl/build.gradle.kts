plugins {
    alias(libs.plugins.valo.android.feature.impl)
}

android {
    namespace = "com.manikant.valo.feature.onboarding.impl"
}

dependencies {
    implementation(projects.features.onboarding.api)
}
