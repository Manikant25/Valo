plugins {
    alias(libs.plugins.valo.android.feature.impl)
}

android {
    namespace = "com.manikant.valo.feature.debug.impl"
}

// Debug builds only (`debugImplementation` in :app). Reaches the pipeline through :core:data's
// interfaces, never through :core:database or capture:* (PROJECT §13).
dependencies {
    implementation(projects.features.debug.api)
    implementation(projects.core.data)
    implementation(projects.core.ui)
    implementation(libs.androidx.activity.compose)

    testImplementation(libs.kotlinx.coroutines.test)
}
