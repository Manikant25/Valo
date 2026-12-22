// The assistant's tools (PROJECT.md §7, §13 `:domain:tools`): the schemas the model, the grammar
// and the Python evals share, argument validation, and the executor that runs a call on the
// engines. Pure Kotlin, so `tools-cli` and the evals can run the real tools on a desktop.
plugins {
    alias(libs.plugins.valo.jvm.library)
}

dependencies {
    api(projects.domain.engines)
    // The v1 category ids the `category` enum lists, and the reconciled ledger AssistantLedger builds from.
    api(projects.domain.ledger)
    api(libs.kotlinx.serialization.json)
}

// ToolSchemasSeedsTest keeps evals/seeds/tools.json equal to ToolSchemas. Run
// `./gradlew :domain:tools:test -Pvalo.writeToolSeeds` to rewrite the file after changing a tool.
tasks.test {
    val seeds = rootProject.layout.projectDirectory.file("evals/seeds/tools.json")
    inputs.file(seeds).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("toolSeeds")
    systemProperty("valo.toolSeeds", seeds.asFile.absolutePath)
    if (providers.gradleProperty("valo.writeToolSeeds").isPresent) {
        systemProperty("valo.writeToolSeeds", "true")
        outputs.upToDateWhen { false }
    }
}
