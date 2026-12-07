package com.manikant.valo.buildlogic

import dev.detekt.gradle.extensions.DetektExtension
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

/**
 * detekt with the default rules plus the overrides in `config/detekt/detekt.yml`.
 * `./gradlew detekt` checks every module without type resolution, which keeps it fast;
 * formatting is ktlint's job (see [configureSpotless]), so detekt doesn't repeat it.
 */
internal fun Project.configureDetekt() {
    pluginManager.apply(libs.pluginId("detekt"))

    extensions.configure<DetektExtension> {
        buildUponDefaultConfig.set(true)
        config.setFrom(rootDir.resolve("config/detekt/detekt.yml"))
        basePath.set(rootDir)
        parallel.set(true)
    }
}
