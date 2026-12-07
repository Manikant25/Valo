import com.manikant.valo.buildlogic.libs
import com.manikant.valo.buildlogic.library
import com.manikant.valo.buildlogic.pluginId
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies

/**
 * `valo.android.feature.impl`: a feature's screens, ViewModels and navigation entry.
 * Gets the design system, navigation and lifecycle-aware Compose APIs.
 *
 * Dependency rule (PROJECT.md §13): an `:impl` module may depend on other features' `:api`
 * modules only. `:app` wires the impls together.
 */
class AndroidFeatureImplConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("valo.android.library")
        pluginManager.apply("valo.android.compose")
        pluginManager.apply(libs.pluginId("kotlin-serialization"))

        dependencies {
            add("implementation", project(":core:designsystem"))
            add("implementation", libs.library("androidx-compose-material3"))
            add("implementation", libs.library("androidx-navigation-compose"))
            add("implementation", libs.library("androidx-lifecycle-runtime-compose"))
            add("implementation", libs.library("androidx-lifecycle-viewmodel-compose"))
        }
    }
}
