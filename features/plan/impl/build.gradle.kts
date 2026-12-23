plugins {
    alias(libs.plugins.valo.android.feature.impl)
    alias(libs.plugins.valo.android.screenshots)
}

android {
    namespace = "com.manikant.valo.feature.plan.impl"

    testOptions {
        // Robolectric needs the merged resources for the Compose tests.
        unitTests.isIncludeAndroidResources = true
    }
}

// Plan reads goals, budgets, dues and subscriptions through :core:data's PlanRepository
// (PROJECT §13), and draws amounts with :core:ui's money components.
dependencies {
    implementation(projects.features.plan.api)
    implementation(projects.core.data)
    implementation(projects.core.ui)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.robolectric)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
