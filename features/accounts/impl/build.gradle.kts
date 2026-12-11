plugins {
    alias(libs.plugins.valo.android.feature.impl)
}

android {
    namespace = "com.manikant.valo.feature.accounts.impl"
}

dependencies {
    implementation(projects.features.accounts.api)
    implementation(projects.core.ui)
}
