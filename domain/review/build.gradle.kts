// The monthly review's facts (APP_SPEC H-04, #46): a deterministic composer that picks a few facts
// about the month just ended from the same engines and display strings the assistant's tools use.
// Pure Kotlin, so the facts are tested on the generator personas and the model's rewrite (in
// `:ai:assistant`) is grounded against exactly these strings.
plugins {
    alias(libs.plugins.valo.jvm.library)
}

dependencies {
    // ToolLedger: the ledger, today, the number style, payday, anchors, goals and names.
    api(projects.domain.tools)

    // The persona tests run generator fixtures through the real ledger, as the golden tests do.
    testImplementation(testFixtures(projects.domain.ledger))
    testImplementation(libs.kotlinx.serialization.json)
}

// The persona tests read the generator's fixtures (evals/fixtures) as test input.
tasks.test {
    val fixtures = rootProject.layout.projectDirectory.dir("evals/fixtures")
    inputs.dir(fixtures).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("fixtures")
    systemProperty("valo.fixtures", fixtures.asFile.absolutePath)
}
