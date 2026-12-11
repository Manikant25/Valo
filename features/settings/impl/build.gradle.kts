plugins {
    alias(libs.plugins.valo.android.feature.impl)
}

android {
    namespace = "com.manikant.valo.feature.settings.impl"
}

dependencies {
    implementation(projects.features.settings.api)
}
