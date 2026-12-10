plugins {
    alias(libs.plugins.valo.jvm.library)
}

dependencies {
    api(projects.core.model)

    // The golden tests run generator fixtures through the real ledger before the engines.
    testImplementation(projects.domain.ledger)
    testImplementation(testFixtures(projects.domain.ledger))
    testImplementation(libs.kotlinx.serialization.json)
}

// The golden tests read the generator's persona fixtures (evals/fixtures) as test input.
tasks.test {
    val fixtures = rootProject.layout.projectDirectory.dir("evals/fixtures")
    inputs.dir(fixtures).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("fixtures")
    systemProperty("valo.fixtures", fixtures.asFile.absolutePath)
}
