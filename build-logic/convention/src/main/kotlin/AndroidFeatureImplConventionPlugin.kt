import com.manikant.valo.buildlogic.library
import com.manikant.valo.buildlogic.libs
import com.manikant.valo.buildlogic.pluginId
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies

/**
 * `valo.android.feature.impl`: a feature's screens, ViewModels, navigation entry and Koin module.
 * Gets the design system, navigation, lifecycle-aware Compose APIs and Koin (`koinViewModel()`),
 * plus `koin-test` so each feature can `verify()` its own module.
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

            val koinBom = platform(libs.library("koin-bom"))
            add("implementation", koinBom)
            add("implementation", libs.library("koin-core"))
            add("implementation", libs.library("koin-compose-viewmodel"))
            add("testImplementation", koinBom)
            add("testImplementation", libs.library("koin-test"))
        }
    }
}
