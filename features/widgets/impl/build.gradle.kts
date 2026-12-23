plugins {
    alias(libs.plugins.valo.android.feature.impl)
    alias(libs.plugins.valo.android.screenshots)
}

android {
    namespace = "com.manikant.valo.feature.widgets.impl"

    testOptions {
        // Robolectric needs the merged resources for the widget's and the options screen's tests.
        unitTests.isIncludeAndroidResources = true
    }
}

// The widget reads safe-to-spend through :core:data's interfaces (PROJECT §13), the privacy mode and
// numbering from :core:datastore, and keeps its own option (hide amounts) in a small DataStore.
dependencies {
    implementation(projects.features.widgets.api)
    implementation(projects.core.data)
    implementation(projects.core.datastore)
    implementation(projects.core.ui)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.glance.appwidget)
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.android)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.glance.appwidget.testing)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.robolectric)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
