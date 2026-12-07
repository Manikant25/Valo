plugins {
    alias(libs.plugins.valo.android.application)
    alias(libs.plugins.valo.android.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.manikant.valo"

    defaultConfig {
        applicationId = "com.manikant.valo"
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            // R8 shrinking, optimisation and resource shrinking for all code. The template's
            // packageScope limited optimisation to androidx/kotlin/kotlinx and skipped Valo's own code.
            optimization {
                enable = true
            }
        }
    }
}

dependencies {
    implementation(projects.core.designsystem)
    implementation(projects.features.home.api)
    implementation(projects.features.home.impl)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
