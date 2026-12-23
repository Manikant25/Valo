// LiteRT-LM runtime for the `:ai:llm` interfaces (Android only). Models are .litertlm files that
// the app downloads at run time; they are never bundled in the APK.
plugins {
    alias(libs.plugins.valo.android.library)
}

android {
    namespace = "com.manikant.valo.ai.llm.litertlm"
    defaultConfig {
        // LiteRT-LM's AAR ships no keep rules for its JNI classes; release builds shrink with R8.
        consumerProguardFiles("consumer-rules.pro")
    }
}

dependencies {
    api(projects.ai.llm)
    implementation(libs.litertlm.android)

    testImplementation(libs.kotlinx.coroutines.test)
}
