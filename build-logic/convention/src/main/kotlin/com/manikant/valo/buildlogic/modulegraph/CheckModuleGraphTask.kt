package com.manikant.valo.buildlogic.modulegraph

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction

/**
 * Checks one module's declared dependencies against [ModuleGraphRules] and fails the build on
 * any violation. Run it for every module with `./gradlew checkModuleGraph`; `check` runs it too.
 *
 * Dependencies are passed as `configuration|target` strings so the inputs stay simple and
 * configuration-cache friendly.
 */
@CacheableTask
abstract class CheckModuleGraphTask : DefaultTask() {

    @get:Input
    abstract val modulePath: Property<String>

    @get:Input
    abstract val appliedPlugins: SetProperty<String>

    @get:Input
    abstract val projectDependencies: ListProperty<String>

    @get:Input
    abstract val externalDependencies: ListProperty<String>

    /** Written on success, so the task is up to date until the module's dependencies change. */
    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val snapshot = ModuleSnapshot(
            path = modulePath.get(),
            plugins = appliedPlugins.get(),
            projectDependencies = projectDependencies.get().map(::decode),
            externalDependencies = externalDependencies.get().map(::decode),
        )
        val violations = ModuleGraphRules.check(snapshot)
        if (violations.isNotEmpty()) {
            throw GradleException(
                "Module dependency rules broken (PROJECT.md §13):\n" + violations.joinToString("\n") { "  - $it" },
            )
        }
        report.get().asFile.writeText("${snapshot.path}: OK\n")
    }

    private fun decode(encoded: String): DeclaredDependency {
        val (configuration, target) = encoded.split(SEPARATOR, limit = 2)
        return DeclaredDependency(configuration, target)
    }

    internal companion object {
        const val SEPARATOR = "|"
    }
}
