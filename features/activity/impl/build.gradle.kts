plugins {
    alias(libs.plugins.valo.android.feature.impl)
    alias(libs.plugins.valo.android.screenshots)
}

android {
    namespace = "com.manikant.valo.feature.activity.impl"

    testOptions {
        // Robolectric needs the merged resources for the Compose tests.
        unitTests.isIncludeAndroidResources = true
    }
}

// Quick add reads sentences and listens, and receipt scanning reads photos, through :core:data's
// interfaces (PROJECT §13); "This number looks wrong" saves its local report through :core:datastore's.
dependencies {
    implementation(projects.features.activity.api)
    implementation(projects.core.data)
    implementation(projects.core.datastore)
    implementation(projects.core.ui)
    implementation(libs.androidx.activity.compose)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.robolectric)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
