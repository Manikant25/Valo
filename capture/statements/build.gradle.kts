plugins {
    alias(libs.plugins.valo.android.library)
}

android {
    namespace = "com.manikant.valo.capture.statements"
}

dependencies {
    api(projects.core.model)
    implementation(libs.androidx.annotation)
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.android)

    testImplementation(libs.kotlinx.serialization.json)
    // Writes the synthetic statement PDFs and stands in for the platform's text extraction.
    testImplementation(libs.pdfbox)

    // On a device: PdfRenderer decrypting the committed fixture (CI only compiles these).
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
}

// The fixture tests read the generator's v1 statements (evals/fixtures/v1) as ground truth, and
// check the one committed PDF (the on-device test's) against them.
tasks.withType<Test>().configureEach {
    val fixtures = rootProject.layout.projectDirectory.dir("evals/fixtures/v1")
    inputs.dir(fixtures).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("fixtures")
    inputs.dir("src/androidTest/assets").withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("devicePdf")
    systemProperty("valo.fixtures.v1", fixtures.asFile.absolutePath)
}
