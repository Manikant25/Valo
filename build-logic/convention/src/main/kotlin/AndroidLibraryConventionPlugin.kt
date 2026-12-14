import com.android.build.api.dsl.LibraryExtension
import com.manikant.valo.buildlogic.JAVA_VERSION
import com.manikant.valo.buildlogic.configureDetekt
import com.manikant.valo.buildlogic.configureKotlinAndroid
import com.manikant.valo.buildlogic.configureSpotless
import com.manikant.valo.buildlogic.configureValoLintChecks
import com.manikant.valo.buildlogic.library
import com.manikant.valo.buildlogic.libs
import com.manikant.valo.buildlogic.modulegraph.configureModuleGraphCheck
import com.manikant.valo.buildlogic.regexcheck.configureIcuRegexCheck
import com.manikant.valo.buildlogic.version
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies

/** `valo.android.library`: shared defaults for every Android library module. */
class AndroidLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.library")

        extensions.configure<LibraryExtension> {
            compileSdk {
                version = release(libs.version("compileSdk").toInt()) {
                    minorApiLevel = libs.version("compileSdkMinor").toInt()
                }
            }
            defaultConfig {
                minSdk = libs.version("minSdk").toInt()
                testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
            }
            compileOptions {
                sourceCompatibility = JAVA_VERSION
                targetCompatibility = JAVA_VERSION
            }
        }
        configureKotlinAndroid()
        configureSpotless()
        configureDetekt()
        configureModuleGraphCheck()
        configureIcuRegexCheck()
        configureValoLintChecks()

        dependencies {
            add("testImplementation", libs.library("junit"))
        }
    }
}
