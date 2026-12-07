package com.manikant.valo.buildlogic

import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies

/**
 * Adds Valo's custom lint checks (`:lint-rules`, e.g. no hard-coded colours outside the design
 * system) to an Android module. They run in the module's own `lint<Variant>` task, and in `:app`'s,
 * which also lints every library module it depends on (`checkDependencies`).
 */
internal fun Project.configureValoLintChecks() {
    dependencies {
        add("lintChecks", project(":lint-rules"))
    }
}
