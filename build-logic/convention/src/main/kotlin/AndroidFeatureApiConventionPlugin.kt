import com.manikant.valo.buildlogic.libs
import com.manikant.valo.buildlogic.library
import com.manikant.valo.buildlogic.pluginId
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies

/**
 * `valo.android.feature.api`: a feature's public contract (type-safe routes, deep links, public
 * models). No Compose and no screens: other features may depend on an `:api` module, never on `:impl`.
 */
class AndroidFeatureApiConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("valo.android.library")
        pluginManager.apply(libs.pluginId("kotlin-serialization"))

        dependencies {
            add("api", libs.library("kotlinx-serialization-core"))
        }
    }
}
