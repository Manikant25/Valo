plugins {
    alias(libs.plugins.valo.android.feature.impl)
}

android {
    namespace = "com.manikant.valo.feature.home.impl"
}

dependencies {
    implementation(projects.features.home.api)
    implementation(libs.androidx.activity.compose)
}
