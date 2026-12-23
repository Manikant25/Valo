plugins {
    alias(libs.plugins.valo.jvm.library)
}

dependencies {
    // The pipeline hands the ledger its input type, CapturedTransaction.
    api(projects.domain.ledger)
    api(projects.core.model)
    // The active region packs: formats, sender scheme and classifier rules.
    api(projects.domain.regions)
    // The model's extraction answer as JSON (ExtractionJson).
    implementation(libs.kotlinx.serialization.json)

    // The India pack's real rules, so the India tests run unchanged.
    testImplementation(projects.packs.india)
}

// The fixture tests read the generator's persona fixtures and the S1 extraction set (evals/fixtures).
tasks.test {
    val fixtures = rootProject.layout.projectDirectory.dir("evals/fixtures")
    inputs.dir(fixtures).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("fixtures")
    systemProperty("valo.fixtures", fixtures.asFile.absolutePath)
}
