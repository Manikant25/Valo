import com.android.build.api.variant.ResValue
import com.manikant.valo.buildlogic.releasecheck.configureReleaseContentCheck

plugins {
    alias(libs.plugins.valo.android.application)
    alias(libs.plugins.valo.android.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.baselineprofile)
}

android {
    namespace = "com.manikant.valo"

    testOptions {
        // Robolectric needs the merged resources for the shell's Compose tests.
        unitTests.isIncludeAndroidResources = true
    }

    defaultConfig {
        applicationId = "com.manikant.valo"
        versionCode = 1
        versionName = "0.1.0"
    }

    buildFeatures {
        // launcher_label, set per variant below.
        resValues = true
    }

    packaging {
        jniLibs {
            // LiteRT-LM has no 32-bit build (liblitertlm_jni.so is arm64-v8a and x86_64 only), so the
            // LiteRT libraries it pulls in for armeabi-v7a could never load the model: leave them out
            // (#183). Only the runtime goes: SQLCipher and the other native libraries keep every ABI,
            // so a 32-bit-only phone still installs Valo and runs it as Valo Lite (DeviceGate sends a
            // phone without a 64-bit runtime ABI there). checkReleaseContents fails if any come back.
            // ML Kit's OCR library (receipt scanning, #304) goes the same way: 32-bit phones say
            // scanning isn't available instead of shipping about 30 MB they could rarely use.
            excludes += listOf("armeabi-v7a", "armeabi", "x86").flatMap { abi ->
                listOf("**/$abi/libLiteRt*.so", "**/$abi/liblitert*.so", "**/$abi/libmlkit*.so")
            }
        }
    }

    buildTypes {
        release {
            // R8 shrinking, optimisation and resource shrinking for all code. The template's
            // packageScope limited optimisation to androidx/kotlin/kotlinx and skipped Valo's own code.
            optimization {
                enable = true
            }
        }
    }
}

androidComponents {
    // The baselineprofile plugin records profiles on "nonMinified*" copies of release. AGP 9's
    // optimization block is copied with them and keeps R8 on, which would record obfuscated names.
    // Turn it off after the plugin has created those build types, so profiles use real names that
    // R8 then maps for the actual release build.
    //
    // Only these measurement build types are profileable from the shell (Macrobenchmark, Perfetto).
    // Release builds that ship to users are not. They install next to the app as
    // `<applicationId>.benchmark`, so a measurement never replaces (or, when Gradle uninstalls
    // after a connected run, removes) the app and its data on a phone that also uses it.
    finalizeDsl { android ->
        android.buildTypes
            .filter { it.name.startsWith("nonMinified") || it.name.startsWith("benchmark") }
            .forEach { buildType ->
                buildType.isProfileable = true
                buildType.applicationIdSuffix = ".benchmark"
                if (buildType.name.startsWith("nonMinified")) buildType.optimization.enable = false
            }
    }
}

/**
 * Copies the synthetic generator's v1 personas (`evals/fixtures/v1`) under `fixtures/v1/` for the
 * debug screens' "Load persona". Synthetic data only, and only in debug builds: release APKs carry
 * no fixtures, and nothing is copied into the source tree.
 */
abstract class PackageFixtureAssets : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val fixtures: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @get:Inject
    abstract val fileSystem: FileSystemOperations

    @TaskAction
    fun copy() {
        fileSystem.sync {
            from(fixtures) { into("fixtures/v1") }
            into(outputDirectory)
        }
    }
}

val packageFixtureAssets = tasks.register<PackageFixtureAssets>("packageFixtureAssets") {
    fixtures.set(rootProject.layout.projectDirectory.dir("evals/fixtures/v1"))
    outputDirectory.set(layout.buildDirectory.dir("generated/fixtureAssets"))
}

/**
 * Copies the S1 prompts (`evals/spikes/prompts`) and seed questions and tools (`evals/seeds`) under
 * `playground/` for the debug LLM playground, and the S5 spot check's subset
 * (`evals/sets/spot_check.jsonl`, written by `python -m evals.harness.spot_check subset`) for its
 * screen, flat, as the files are named in the repository. Debug builds only, like the fixtures.
 */
abstract class PackagePlaygroundAssets : DefaultTask() {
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
            from(sources) { into("playground") }
            into(outputDirectory)
        }
    }
}

val packagePlaygroundAssets = tasks.register<PackagePlaygroundAssets>("packagePlaygroundAssets") {
    val evals = rootProject.layout.projectDirectory.dir("evals")
    sources.from(
        evals.file("spikes/prompts/extraction_system.txt"),
        evals.file("spikes/prompts/extraction_schema.json"),
        evals.file("spikes/prompts/tools_system.txt"),
        evals.file("seeds/questions.jsonl"),
        evals.file("seeds/tools.json"),
        evals.file("sets/spot_check.jsonl"),
    )
    outputDirectory.set(layout.buildDirectory.dir("generated/playgroundAssets"))
}

androidComponents.onVariants(androidComponents.selector().withBuildType("debug")) { variant ->
    variant.sources.assets?.addGeneratedSourceDirectory(packageFixtureAssets, PackageFixtureAssets::outputDirectory)
    variant.sources.assets?.addGeneratedSourceDirectory(
        packagePlaygroundAssets,
        PackagePlaygroundAssets::outputDirectory,
    )
}

// The launcher, recents and the widget picker name each build, so the debug, full and benchmark
// builds installed next to each other can be told apart (#243 QA-61). Release builds are "Valo".
androidComponents.onVariants { variant ->
    val buildType = variant.buildType.orEmpty()
    val label = when {
        buildType == "debug" && variant.flavorName == "full" -> "Valo full debug"
        buildType == "debug" -> "Valo debug"
        buildType.startsWith("benchmark") || buildType.startsWith("nonMinified") -> "Valo bench"
        else -> "Valo"
    }
    variant.resValues.put(
        variant.makeResValueKey("string", "launcher_label"),
        ResValue(label, "The app's name in the launcher, recents and the widget picker"),
    )
}

// Every build type but debug (release and the baseline-profile copies of it) compiles the
// no-op DeveloperScreens from src/nonDebug; debug has its own in src/debug.
androidComponents.onVariants { variant ->
    if (variant.buildType != "debug") variant.sources.kotlin?.addStaticSourceDirectory("src/nonDebug/java")
}

// checkReleaseContents: the release APKs carry no developer screens, LLM playground, fixtures or
// playground prompts. The LiteRT-LM runtime ships since #46 (release loads the downloaded model),
// for 64-bit ABIs only (#183): the check fails on a 32-bit LiteRT library or a missing arm64 one.
configureReleaseContentCheck()

// Baseline + Startup Profiles from :benchmarks (see BaselineProfileGenerator). Both flavors share
// the startup path, so the profile is merged into src/main. Generation is manual, not part of builds.
baselineProfile {
    mergeIntoMain = true
    saveInSrc = true
    automaticGenerationDuringBuild = false
    dexLayoutOptimization = true
}

dependencies {
    baselineProfile(projects.benchmarks)
    implementation(libs.androidx.profileinstaller)
    // WorkManager is initialised on demand by ValoApplication (the model's background work).
    implementation(libs.androidx.work.runtime)

    implementation(projects.capture.notifications)
    implementation(projects.capture.statements)
    // SMS only in the direct-APK build: the play flavor has no SMS code or permission (checkSmsPermissions).
    fullImplementation(projects.capture.sms)
    implementation(projects.core.data)
    implementation(projects.core.database)
    implementation(projects.core.datastore)
    implementation(projects.core.designsystem)
    implementation(projects.core.security)
    implementation(projects.core.ui)
    // The region packs this build bundles; :app wires them into the core's registry.
    implementation(projects.packs.india)
    implementation(projects.features.home.api)
    implementation(projects.features.home.impl)
    implementation(projects.features.activity.api)
    implementation(projects.features.activity.impl)
    implementation(projects.features.assistant.api)
    implementation(projects.features.assistant.impl)
    implementation(projects.features.plan.api)
    implementation(projects.features.plan.impl)
    implementation(projects.features.accounts.api)
    implementation(projects.features.accounts.impl)
    implementation(projects.features.alerts.api)
    implementation(projects.features.alerts.impl)
    implementation(projects.features.settings.api)
    implementation(projects.features.settings.impl)
    implementation(projects.features.lock.api)
    implementation(projects.features.lock.impl)
    implementation(projects.features.onboarding.api)
    implementation(projects.features.onboarding.impl)
    implementation(projects.features.widgets.api)
    implementation(projects.features.widgets.impl)
    // The developer screens (T-11) and the data layer they run on: debug builds only.
    debugImplementation(projects.features.debug.api)
    debugImplementation(projects.features.debug.impl)
    // The on-device model's runtime (LiteRT-LM, with its native library) and Valo's brain download
    // (#46): release builds load the downloaded file, debug builds also an adb-pushed one.
    implementation(projects.ai.llmLitertlm)
    implementation(projects.ai.modelstore)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.adaptive)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.android)
    implementation(libs.koin.compose.viewmodel)

    testImplementation(libs.junit)
    testImplementation(platform(libs.koin.bom))
    testImplementation(libs.koin.test)
    testImplementation(libs.kotlinx.coroutines.test)
    // The shell's navigation tests run Compose on the JVM with Robolectric.
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.robolectric)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
