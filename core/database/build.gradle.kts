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
    // The migration tests read every exported schema version as an asset (test APKs only).
    sourceSets.getByName("test").assets.directories.add("$projectDir/schemas")
}

dependencies {
    api(projects.core.model)
    api(libs.kotlinx.coroutines.core)
    implementation(projects.core.security)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.sqlcipher.android)
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.android)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.junit)

    // On a device: SQLCipher's native library and the Keystore don't exist on the JVM.
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
