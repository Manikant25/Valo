plugins {
    alias(libs.plugins.valo.android.feature.impl)
    alias(libs.plugins.valo.android.screenshots)
}

android {
    namespace = "com.manikant.valo.feature.activity.impl"
}

// Quick add reads sentences and listens through :core:data's interfaces (PROJECT §13).
dependencies {
    implementation(projects.features.activity.api)
    implementation(projects.core.data)
    implementation(projects.core.ui)
    implementation(libs.androidx.activity.compose)

    testImplementation(libs.kotlinx.coroutines.test)
}
