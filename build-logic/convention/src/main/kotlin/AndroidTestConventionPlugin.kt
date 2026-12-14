import com.android.build.api.dsl.TestExtension
import com.manikant.valo.buildlogic.JAVA_VERSION
import com.manikant.valo.buildlogic.configureDetekt
import com.manikant.valo.buildlogic.configureKotlinAndroid
import com.manikant.valo.buildlogic.configureSpotless
import com.manikant.valo.buildlogic.libs
import com.manikant.valo.buildlogic.modulegraph.configureModuleGraphCheck
import com.manikant.valo.buildlogic.regexcheck.configureIcuRegexCheck
import com.manikant.valo.buildlogic.version
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

/**
 * `valo.android.test`: a `com.android.test` module that drives the app from outside, such as
 * `:benchmarks` (Baseline Profile generation and Macrobenchmark). Mirrors the app's flavors so
 * each app variant has a matching test variant.
 */
class AndroidTestConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.test")

        extensions.configure<TestExtension> {
            compileSdk {
                version = release(libs.version("compileSdk").toInt()) {
                    minorApiLevel = libs.version("compileSdkMinor").toInt()
                }
            }
            defaultConfig {
                minSdk = libs.version("minSdk").toInt()
                targetSdk = libs.version("targetSdk").toInt()
                testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
            }
            compileOptions {
                sourceCompatibility = JAVA_VERSION
                targetCompatibility = JAVA_VERSION
            }
            flavorDimensions += DISTRIBUTION
            productFlavors {
                create("play") { dimension = DISTRIBUTION }
                create("full") { dimension = DISTRIBUTION }
            }
        }
        configureKotlinAndroid()
        configureSpotless()
        configureDetekt()
        configureModuleGraphCheck()
        configureIcuRegexCheck()
    }

    private companion object {
        const val DISTRIBUTION = "distribution"
    }
}
