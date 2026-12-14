package com.manikant.valo.buildlogic.regexcheck

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.kotlin.dsl.register

/**
 * Checks the regular expressions in one module's shipped Kotlin sources against [IcuRegexRules]
 * and fails the build on any that Android's ICU engine would reject. Run it for every module with
 * `./gradlew checkIcuRegex`; `check` runs it too.
 */
@CacheableTask
abstract class CheckIcuRegexTask : DefaultTask() {

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val problems = sources.files.sortedBy { it.path }.flatMap { file ->
            IcuRegexRules.check(file.readText()).map { "${file.path}: $it" }
        }
        if (problems.isNotEmpty()) {
            throw GradleException(
                "Regex Android's ICU engine rejects (escape literal braces, issue #89):\n" +
                    problems.joinToString("\n") { "  - $it" },
            )
        }
        report.get().asFile.writeText("OK\n")
    }
}

/**
 * Registers `checkIcuRegex` for this module over every Kotlin source set except the test ones,
 * and hooks it into `check`. Tests run on the JVM only, so their patterns never meet ICU.
 */
internal fun Project.configureIcuRegexCheck() {
    val shipped = fileTree("src") {
        include("**/*.kt")
        exclude("test/**", "test*/**", "androidTest*/**")
    }
    val checkTask = tasks.register<CheckIcuRegexTask>("checkIcuRegex") {
        group = "verification"
        description = "Checks that every regex in this module's sources compiles on Android (ICU)."
        sources.from(shipped)
        report.set(layout.buildDirectory.file("reports/icu-regex/result.txt"))
    }
    tasks.matching { it.name == "check" }.configureEach { dependsOn(checkTask) }
}
