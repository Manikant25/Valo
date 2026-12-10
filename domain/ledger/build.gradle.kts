plugins {
    alias(libs.plugins.valo.jvm.library)
    // The persona fixture loader is shared with the engines' golden tests.
    `java-test-fixtures`
}

dependencies {
    api(projects.core.model)

    testFixturesImplementation(libs.kotlinx.serialization.json)
    testImplementation(libs.kotlinx.serialization.json)
}

// The golden tests read the generator's persona fixtures (evals/fixtures) as test input.
tasks.test {
    val fixtures = rootProject.layout.projectDirectory.dir("evals/fixtures")
    inputs.dir(fixtures).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("fixtures")
    systemProperty("valo.fixtures", fixtures.asFile.absolutePath)
}
