plugins {
    alias(libs.plugins.valo.android.feature.impl)
    alias(libs.plugins.valo.android.screenshots)
}

android {
    namespace = "com.manikant.valo.feature.activity.impl"
}

dependencies {
    implementation(projects.features.activity.api)
    implementation(projects.core.ui)
}
