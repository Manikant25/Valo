// The assistant (PROJECT.md §8 job 2, §13 `:ai:assistant`): prompt building, tool-call parsing
// and the local tool loop over `:ai:llm`'s LlmEngine. Pure Kotlin: the runtime is injected, so the
// loop runs in unit tests and, later, on a desktop runtime for the evals.
plugins {
    alias(libs.plugins.valo.jvm.library)
}

dependencies {
    api(projects.ai.llm)
    api(projects.domain.tools)
    // The monthly review's facts, which MonthlyReviewWriter rewrites and grounds.
    api(projects.domain.review)
    api(libs.kotlinx.coroutines.core)
    // Answers are Markdown (#274): parsed here, so grounding reads their plain text and the chat draws them.
    implementation(libs.commonmark)
    implementation(libs.commonmark.ext.gfm.tables)

    testImplementation(libs.kotlinx.coroutines.test)
}
