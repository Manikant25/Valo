plugins {
    alias(libs.plugins.valo.android.library)
}

android {
    namespace = "com.manikant.valo.core.data"

    testOptions {
        // The backup round-trip tests run the real schema in memory under Robolectric.
        unitTests.isIncludeAndroidResources = true
    }
}

// Repositories over the database and the capture sources (PROJECT §13). Features see only the
// interfaces and the domain types; the database and capture modules stay implementation details.
dependencies {
    api(projects.core.model)
    // Receipt scanning (#304): ML Kit's bundled OCR reads the photo on the phone. Its usage-stats
    // uploader (data-transport's CCT backend) is unregistered in this module's manifest, so nothing
    // is sent to Google; checkNetworkAccess fails if the registration comes back.
    implementation(libs.mlkit.text.recognition)
    api(projects.domain.ingest)
    api(projects.domain.engines)
    // The on-device model through :ai:llm's interfaces; :app binds the runtime (ExtractionModel).
    api(projects.ai.llm)
    // The assistant's tool loop, over the same model and the pipeline's ledger.
    api(projects.ai.assistant)
    implementation(projects.core.database)
    // The home currency and region-pack settings.
    implementation(projects.core.datastore)
    implementation(projects.capture.statements)
    // Quick-add sentences, typed or said, read with fixed rules (QuickAddReader).
    implementation(projects.capture.quickadd)
    // The backup file's envelope (SealedArchive: Argon2id + AES-GCM).
    implementation(projects.core.security)
    implementation(libs.kotlinx.serialization.json)
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.android)
    // The model's background work (ModelExtractionWorker).
    implementation(libs.androidx.work.runtime)

    testImplementation(libs.kotlinx.coroutines.test)
    // The generator personas are Indian: the tests read them with the India pack, as :app does.
    testImplementation(projects.packs.india)
    testImplementation(platform(libs.koin.bom))
    testImplementation(libs.koin.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.androidx.room.runtime)
}

// The repository tests replay generator v1 personas (evals/fixtures/v1) through the real pipeline.
tasks.withType<Test>().configureEach {
    val fixtures = rootProject.layout.projectDirectory.dir("evals/fixtures/v1")
    inputs.dir(fixtures).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("fixtures")
    systemProperty("valo.fixtures.v1", fixtures.asFile.absolutePath)
    // The extractor tests use the S1 prompt and schema the app packages.
    val prompts = rootProject.layout.projectDirectory.dir("evals/spikes/prompts")
    inputs.dir(prompts).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("prompts")
    systemProperty("valo.prompts", prompts.asFile.absolutePath)
    // The few-shot bank is checked against the eval questions, so retrieval can't leak them.
    val evalQuestions = rootProject.layout.projectDirectory.file("evals/seeds/questions.jsonl")
    inputs.file(evalQuestions).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("evalQuestions")
    systemProperty("valo.evalQuestions", evalQuestions.asFile.absolutePath)
    // And against the S5 question set and the held-out balance set, which the model is scored on.
    val evalSets = rootProject.layout.projectDirectory.dir("evals/sets")
    inputs.dir(evalSets).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("evalSets")
    systemProperty("valo.evalSets", evalSets.asFile.absolutePath)
}

/**
 * Copies the S1 extraction prompt and its JSON Schema (`evals/spikes/prompts`) under
 * `extraction/` for the on-device extractor, so the app runs exactly what the evals measured.
 */
abstract class PackageExtractionPrompts : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val sources: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @get:Inject
    abstract val fileSystem: FileSystemOperations

    @TaskAction
    fun copy() {
        fileSystem.sync {
            from(sources) { into("extraction") }
            into(outputDirectory)
        }
    }
}

val packageExtractionPrompts = tasks.register<PackageExtractionPrompts>("packageExtractionPrompts") {
    val prompts = rootProject.layout.projectDirectory.dir("evals/spikes/prompts")
    sources.from(prompts.file("extraction_system.txt"), prompts.file("extraction_schema.json"))
    outputDirectory.set(layout.buildDirectory.dir("generated/extractionPrompts"))
}

androidComponents.onVariants { variant ->
    variant.sources.assets?.addGeneratedSourceDirectory(
        packageExtractionPrompts,
        PackageExtractionPrompts::outputDirectory,
    )
}
