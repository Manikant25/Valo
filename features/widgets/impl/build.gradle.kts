plugins {
    alias(libs.plugins.valo.android.feature.impl)
}

android {
    namespace = "com.manikant.valo.feature.widgets.impl"
}

dependencies {
    implementation(projects.features.widgets.api)
}
