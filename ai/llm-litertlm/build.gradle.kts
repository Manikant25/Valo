// LiteRT-LM runtime for the `:ai:llm` interfaces (Android only). Models are .litertlm files that
// the app downloads at run time; they are never bundled in the APK.
plugins {
    alias(libs.plugins.valo.android.library)
}

android {
    namespace = "com.manikant.valo.ai.llm.litertlm"
}

dependencies {
    api(projects.ai.llm)
    implementation(libs.litertlm.android)

    testImplementation(libs.kotlinx.coroutines.test)
}
