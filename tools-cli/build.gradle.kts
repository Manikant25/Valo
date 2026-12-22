// tools-cli (PROJECT.md §10 "Harness", §13): the evals' way into the shared Kotlin code. JSON lines
// in on stdin, JSON lines out on stdout: a tool call run on a persona's ledger, the prompt a
// question gets, a model reply parsed, an answer's grounding, the safety gate, the scam check and
// template extraction. The Python runner (evals/harness) keeps one process open for a whole run.
//
// Not shipped: it reads the generator's fixtures through `:domain:ledger`'s test fixtures, the
// same loader the golden tests use, and wires the India pack the way `:app` does.
plugins {
    alias(libs.plugins.valo.jvm.library)
    application
}

application {
    mainClass.set("com.manikant.valo.toolscli.MainKt")
    applicationName = "tools-cli"
}

dependencies {
    implementation(projects.ai.assistant)
    implementation(projects.domain.tools)
    implementation(projects.domain.ingest)
    implementation(projects.packs.india)
    implementation(testFixtures(projects.domain.ledger))
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
}

tasks.test {
    val fixtures = rootProject.layout.projectDirectory.dir("evals/fixtures")
    inputs.dir(fixtures).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("fixtures")
    systemProperty("valo.fixtures", fixtures.asFile.absolutePath)
    // SafetySetsTest holds the scam check and the gate to the S5 eval sets.
    val sets = rootProject.layout.projectDirectory.dir("evals/sets")
    inputs.dir(sets).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("sets")
    systemProperty("valo.sets", sets.asFile.absolutePath)
}
