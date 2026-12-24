plugins {
    alias(libs.plugins.valo.android.library)
    alias(libs.plugins.valo.android.compose)
    alias(libs.plugins.valo.android.screenshots)
}

android {
    namespace = "com.manikant.valo.core.designsystem"

    testOptions {
        // Robolectric draws Valo with native graphics in ValoCharacterRenderTest.
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    api(libs.androidx.compose.foundation)
    api(libs.androidx.compose.material3)
    api(libs.androidx.compose.ui)
    api(libs.androidx.compose.ui.graphics)
    api(libs.androidx.compose.ui.text)
    api(libs.kotlinx.coroutines.core)
    implementation(libs.androidx.core.ktx)
    // Glass top and bottom bars (#211); wrapped by GlassState, so no other module sees Haze.
    implementation(libs.haze)
    implementation(libs.haze.blur)

    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.robolectric)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

// ValoCharacterRenderTest saves its drawings here, to look at after a change to the character.
tasks.withType<Test>().configureEach {
    systemProperty("valo.renders", layout.buildDirectory.dir("valo-renders").get().asFile.absolutePath)
}
