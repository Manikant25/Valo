plugins {
    alias(libs.plugins.valo.android.library)
}

android {
    namespace = "com.manikant.valo.core.security"
}

dependencies {
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.android)
}
