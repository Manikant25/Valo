plugins {
    alias(libs.plugins.valo.android.feature.impl)
}

android {
    namespace = "com.manikant.valo.feature.lock.impl"
}

dependencies {
    implementation(projects.features.lock.api)
}
