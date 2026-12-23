// Valo's brain delivery (PROJECT §13 `:ai:modelstore`, #46): the in-app model catalogue, the
// device gate (RAM tiers → lite mode), and the resumable, SHA-256-checked download into
// `filesDir/models/`. Knows no runtime: `:app` hands the downloaded file to LiteRT-LM.
plugins {
    alias(libs.plugins.valo.android.library)
}

android {
    namespace = "com.manikant.valo.ai.modelstore"
}

dependencies {
    api(projects.ai.llm)
    api(libs.kotlinx.coroutines.core)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.work.runtime)
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.android)

    testImplementation(libs.kotlinx.coroutines.test)
}
