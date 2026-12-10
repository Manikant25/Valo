plugins {
    alias(libs.plugins.valo.android.library)
}

android {
    namespace = "com.manikant.valo.core.data"
}

// Repositories over the database and the capture sources (PROJECT §13). Features see only the
// interfaces and the domain types; the database and capture modules stay implementation details.
dependencies {
    api(projects.core.model)
    api(projects.domain.ingest)
    api(projects.domain.engines)
    implementation(projects.core.database)
    implementation(projects.capture.statements)
    implementation(libs.kotlinx.serialization.json)
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.android)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.koin.bom))
    testImplementation(libs.koin.test)
}

// The repository tests replay generator v1 personas (evals/fixtures/v1) through the real pipeline.
tasks.withType<Test>().configureEach {
    val fixtures = rootProject.layout.projectDirectory.dir("evals/fixtures/v1")
    inputs.dir(fixtures).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("fixtures")
    systemProperty("valo.fixtures.v1", fixtures.asFile.absolutePath)
}
