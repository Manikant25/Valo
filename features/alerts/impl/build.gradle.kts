plugins {
    alias(libs.plugins.valo.android.feature.impl)
}

android {
    namespace = "com.manikant.valo.feature.alerts.impl"
}

dependencies {
    implementation(projects.features.alerts.api)

    testImplementation(libs.kotlinx.coroutines.test)
}
