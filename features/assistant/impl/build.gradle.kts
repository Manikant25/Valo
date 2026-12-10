plugins {
    alias(libs.plugins.valo.android.feature.impl)
}

android {
    namespace = "com.manikant.valo.feature.assistant.impl"
}

dependencies {
    implementation(projects.features.assistant.api)
}
