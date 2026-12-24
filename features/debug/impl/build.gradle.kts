plugins {
    alias(libs.plugins.valo.android.feature.impl)
}

android {
    namespace = "com.manikant.valo.feature.debug.impl"
}

// Debug builds only (`debugImplementation` in :app). Reaches the pipeline through :core:data's
// interfaces, never through :core:database or capture:* (PROJECT §13), and the on-device model
// through :ai:llm's, never through the runtime: :app binds PlaygroundRuntime to LiteRT-LM.
dependencies {
    implementation(projects.features.debug.api)
    implementation(projects.features.accounts.api)
    implementation(projects.features.activity.api)
    implementation(projects.core.data)
    implementation(projects.ai.llm)
    implementation(libs.kotlinx.serialization.json)
    implementation(projects.core.ui)
    implementation(libs.androidx.activity.compose)

    testImplementation(libs.kotlinx.coroutines.test)
    // A persona's messages are read with the India pack, as :app wires it.
    testImplementation(projects.packs.india)
}

// The playground's prompt tests read the S1 prompts and seeds that :app packages as debug assets.
tasks.withType<Test>().configureEach {
    val evals = rootProject.layout.projectDirectory.dir("evals")
    inputs.dir(evals.dir("spikes/prompts")).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("prompts")
    inputs.dir(evals.dir("seeds")).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("seeds")
    systemProperty("valo.evals", evals.asFile.absolutePath)
}
