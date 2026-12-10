// The on-device LLM and embedding abstractions (PROJECT.md §4 `LlmEngine`, §13 `:ai:llm`).
// Pure Kotlin, so prompt code, evals and a desktop runtime can use it. Runtimes live in their own
// modules (`:ai:llm-litertlm` for Android) and never leak their types into this API.
plugins {
    alias(libs.plugins.valo.jvm.library)
}

dependencies {
    api(libs.kotlinx.coroutines.core)

    testImplementation(libs.kotlinx.coroutines.test)
}
