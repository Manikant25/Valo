import com.manikant.valo.buildlogic.JAVA_VERSION
import com.manikant.valo.buildlogic.configureDetekt
import com.manikant.valo.buildlogic.configureSpotless
import com.manikant.valo.buildlogic.library
import com.manikant.valo.buildlogic.libs
import com.manikant.valo.buildlogic.modulegraph.configureModuleGraphCheck
import com.manikant.valo.buildlogic.pluginId
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

/** `valo.jvm.library`: a plain Kotlin/JVM module, such as the custom lint checks in `:lint-rules`. */
class JvmLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply(libs.pluginId("kotlin-jvm"))

        extensions.configure<JavaPluginExtension> {
            sourceCompatibility = JAVA_VERSION
            targetCompatibility = JAVA_VERSION
        }
        extensions.configure<KotlinJvmProjectExtension> {
            compilerOptions {
                jvmTarget.set(JvmTarget.fromTarget(JAVA_VERSION.toString()))
            }
        }
        configureSpotless()
        configureDetekt()
        configureModuleGraphCheck()

        dependencies {
            add("testImplementation", libs.library("junit"))
        }
    }
}
