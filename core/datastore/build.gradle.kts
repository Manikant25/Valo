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
    // The beta feedback reports, as JSON built key by key (no generated serializers).
    implementation(libs.kotlinx.serialization.json)
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.android)

    testImplementation(libs.kotlinx.coroutines.test)
}
