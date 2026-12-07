package com.manikant.valo.buildlogic

import com.diffplug.gradle.spotless.SpotlessExtension
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

/**
 * ktlint through Spotless, configured by the root `.editorconfig`.
 * `spotlessCheck` fails on unformatted code; `spotlessApply` fixes it.
 *
 * Every module formats its own sources and build script; the root project also covers the
 * root build scripts and `build-logic` (see `RootConventionPlugin`).
 */
internal fun Project.configureSpotless(
    kotlinTargets: List<String> = listOf("src/**/*.kt"),
    gradleTargets: List<String> = listOf("*.gradle.kts"),
) {
    pluginManager.apply(libs.pluginId("spotless"))
    val ktlintVersion = libs.version("ktlint")
    val editorConfig = rootDir.resolve(".editorconfig")

    extensions.configure<SpotlessExtension> {
        kotlin {
            target(kotlinTargets)
            targetExclude("**/build/**")
            ktlint(ktlintVersion).setEditorConfigPath(editorConfig)
        }
        kotlinGradle {
            target(gradleTargets)
            targetExclude("**/build/**")
            ktlint(ktlintVersion).setEditorConfigPath(editorConfig)
        }
    }
}
