package com.manikant.valo.buildlogic.regioncheck

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.kotlin.dsl.register

/**
 * Fails the build when `core:*` or `domain:*` main code names an India-only rail, bank, unit,
 * currency or sender scheme outside [RegionNeutralRules.ALLOWLIST] (PROJECT §4). Run it with
 * `./gradlew checkRegionNeutral`.
 */
@CacheableTask
abstract class CheckRegionNeutralTask : DefaultTask() {

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    /** Paths in messages and allowances are relative to this directory. */
    @get:Internal
    abstract val root: DirectoryProperty

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val rootDir = root.get().asFile
        val problems = sources.files.sortedBy { it.path }.flatMap { file ->
            val path = file.relativeTo(rootDir).invariantSeparatorsPath
            RegionNeutralRules.check(path, file.readText()).map { "$path: $it" }
        }
        if (problems.isNotEmpty()) {
            throw GradleException(
                "India-only names in the region-neutral core (PROJECT §4); move them into :packs:india, " +
                    "or ask the active packs through :domain:regions:\n" + problems.joinToString("\n") { "  - $it" },
            )
        }
        report.get().asFile.writeText("OK\n")
    }
}

/** Registers `checkRegionNeutral` on the root project over every `core:*` and `domain:*` module's shipped Kotlin. */
internal fun Project.configureRegionNeutralCheck() {
    val shipped = fileTree(rootDir) {
        include("core/*/src/**/*.kt", "domain/*/src/**/*.kt")
        exclude("**/build/**", "*/*/src/test/**", "*/*/src/test*/**", "*/*/src/androidTest*/**")
    }
    tasks.register<CheckRegionNeutralTask>("checkRegionNeutral") {
        group = "verification"
        description = "Checks that core and domain code names no India-only rail, bank or unit (PROJECT §4)."
        sources.from(shipped)
        root.set(layout.projectDirectory)
        report.set(layout.buildDirectory.file("reports/region-neutral/result.txt"))
    }
}
