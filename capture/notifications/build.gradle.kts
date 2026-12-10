plugins {
    alias(libs.plugins.valo.android.library)
}

android {
    namespace = "com.manikant.valo.capture.notifications"
}

dependencies {
    api(projects.core.model)
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.android)
}
