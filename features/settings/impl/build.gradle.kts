plugins {
    alias(libs.plugins.valo.android.feature.impl)
}

android {
    namespace = "com.manikant.valo.feature.settings.impl"
}

dependencies {
    implementation(projects.features.settings.api)
    // T-05 Valo's brain: the model download and device gate (#46).
    implementation(projects.ai.modelstore)
    // Your data (T-07): the backup, export and wipe through :core:data (PROJECT §13).
    implementation(projects.core.data)

    testImplementation(libs.kotlinx.coroutines.test)
}
