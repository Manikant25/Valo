import com.manikant.valo.buildlogic.JAVA_VERSION
import com.manikant.valo.buildlogic.configureDetekt
import com.manikant.valo.buildlogic.configureSpotless
import com.manikant.valo.buildlogic.library
import com.manikant.valo.buildlogic.libs
import com.manikant.valo.buildlogic.modulegraph.configureModuleGraphCheck
import com.manikant.valo.buildlogic.pluginId
import com.manikant.valo.buildlogic.regexcheck.configureIcuRegexCheck
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

/**
 * `valo.jvm.library`: a plain Kotlin/JVM module with no Android or Compose on its classpath, such
 * as `:core:common` or the custom lint checks in `:lint-rules`. For shared code the compiler, not
 * review, keeps platform APIs out, which keeps it ready for `commonMain` and for desktop tools
 * such as the evals. Android Lint still runs through the `lint` task.
 *
 * Kotlin API and language levels stay at the compiler default here. `:lint-rules` pins them lower
 * in its own build file, because only that module runs inside lint's classloader.
 */
class JvmLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply(libs.pluginId("kotlin-jvm"))
        pluginManager.apply(libs.pluginId("android-lint"))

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
        configureIcuRegexCheck()

        dependencies {
            add("testImplementation", libs.library("junit"))
        }
    }
}
