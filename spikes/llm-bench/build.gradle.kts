// S1 Spike C: a standalone benchmark app for on-device LLM and embedding runtimes. Its own
// application ID, so it installs next to Valo without touching it. Models are pushed with adb to
// the app's external files dir (see scripts/run_bench.sh); they are never bundled in the APK.
plugins {
    alias(libs.plugins.valo.android.application)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.manikant.valo.spikes.llmbench"

    defaultConfig {
        applicationId = "com.manikant.valo.spikes.llmbench"
        versionCode = 1
        versionName = "0.1.0"
        // LiteRT-LM ships arm64-v8a and x86_64 native code only.
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }
}

dependencies {
    implementation(projects.ai.llmLitertlm)
    // Direct access for the runtime switches the Valo engine doesn't expose (see RuntimeKnobs).
    implementation(libs.litertlm.android)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
}
