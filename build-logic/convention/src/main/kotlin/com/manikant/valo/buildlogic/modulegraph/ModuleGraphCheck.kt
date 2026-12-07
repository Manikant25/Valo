package com.manikant.valo.buildlogic.modulegraph

import org.gradle.api.Project
import org.gradle.api.artifacts.ExternalModuleDependency
import org.gradle.api.artifacts.ProjectDependency
import org.gradle.kotlin.dsl.register
import org.gradle.kotlin.dsl.withType

/**
 * Registers `checkModuleGraph` for this module and hooks it into `check`. Every convention plugin
 * calls this, so each module checks its own dependencies without reaching into other projects.
 * The providers read the module's declared dependencies once configuration has finished.
 */
internal fun Project.configureModuleGraphCheck() {
    val sep = CheckModuleGraphTask.SEPARATOR
    val modulePath = path
    val plugins = provider { ModuleGraphRules.WATCHED_PLUGINS.filter { pluginManager.hasPlugin(it) }.toSet() }
    val projectDeps = provider {
        configurations.flatMap { configuration ->
            configuration.dependencies.withType<ProjectDependency>().map { "${configuration.name}$sep${it.path}" }
        }
    }
    val externalDeps = provider {
        configurations.flatMap { configuration ->
            configuration.dependencies.withType<ExternalModuleDependency>()
                .map { "${configuration.name}$sep${it.group}:${it.name}" }
        }
    }
    val reportFile = layout.buildDirectory.file("reports/module-graph/result.txt")

    val checkTask = tasks.register<CheckModuleGraphTask>("checkModuleGraph") {
        group = "verification"
        description = "Checks this module's dependencies against the module rules (PROJECT.md §13)."
        this.modulePath.set(modulePath)
        appliedPlugins.set(plugins)
        projectDependencies.set(projectDeps)
        externalDependencies.set(externalDeps)
        report.set(reportFile)
    }
    tasks.matching { it.name == "check" }.configureEach { dependsOn(checkTask) }
}
