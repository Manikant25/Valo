plugins {
    alias(libs.plugins.valo.android.library)
    alias(libs.plugins.valo.android.room)
}

android {
    namespace = "com.manikant.valo.core.database"

    testOptions {
        // Robolectric runs the DAO and migration tests on the JVM; it needs the merged resources.
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    api(projects.core.model)
    api(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.junit)
}
