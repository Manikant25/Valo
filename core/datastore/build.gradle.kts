plugins {
    alias(libs.plugins.valo.android.library)
}

android {
    namespace = "com.manikant.valo.core.datastore"
}

dependencies {
    api(projects.core.common)
    api(libs.kotlinx.coroutines.core)
    implementation(libs.androidx.datastore.preferences)
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.android)

    testImplementation(libs.kotlinx.coroutines.test)
}
