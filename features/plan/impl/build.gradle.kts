plugins {
    alias(libs.plugins.valo.android.feature.impl)
}

android {
    namespace = "com.manikant.valo.feature.plan.impl"
}

dependencies {
    implementation(projects.features.plan.api)
    implementation(projects.core.ui)
}
