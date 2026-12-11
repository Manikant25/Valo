plugins {
    alias(libs.plugins.valo.android.feature.impl)
}

android {
    namespace = "com.manikant.valo.feature.activity.impl"
}

dependencies {
    implementation(projects.features.activity.api)
    implementation(projects.core.ui)
}
