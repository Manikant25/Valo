import com.android.build.api.dsl.ApplicationExtension
import com.manikant.valo.buildlogic.JAVA_VERSION
import com.manikant.valo.buildlogic.configureDetekt
import com.manikant.valo.buildlogic.configureKotlinAndroid
import com.manikant.valo.buildlogic.configureReleaseSigning
import com.manikant.valo.buildlogic.configureSpotless
import com.manikant.valo.buildlogic.configureValoLintChecks
import com.manikant.valo.buildlogic.libs
import com.manikant.valo.buildlogic.modulegraph.configureModuleGraphCheck
import com.manikant.valo.buildlogic.networkcheck.configureNetworkAccessCheck
import com.manikant.valo.buildlogic.regexcheck.configureIcuRegexCheck
import com.manikant.valo.buildlogic.smscheck.configureSmsManifestCheck
import com.manikant.valo.buildlogic.version
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

/**
 * `valo.android.application`: the `:app` module.
 *
 * Adds the two distribution flavors from PROJECT.md §13:
 * - `play`: the Play Store build. Contains no SMS code and no SMS permission.
 * - `full`: the direct-APK build with SMS capture. Separate application ID so both can be installed.
 *
 * Release builds are signed per flavor from Gradle properties or environment variables when they
 * are set (`configureReleaseSigning`); otherwise they stay unsigned.
 *
 * `checkSmsPermissions` (part of `check`) reads each variant's merged manifest and fails if a
 * play variant has any SMS permission or receiver, or a full variant has more than READ_SMS and
 * RECEIVE_SMS.
 *
 * `checkNetworkAccess` (not part of `check`: it builds the release APKs) is the network audit: no
 * cleartext, the strict network security config, no permission APP_SPEC §5 never asks for, and only
 * allowed hosts named in the release dex files.
 */
class AndroidApplicationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.application")

        extensions.configure<ApplicationExtension> {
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
                create(PLAY) {
                    dimension = DISTRIBUTION
                    isDefault = true
                }
                create(FULL) {
                    dimension = DISTRIBUTION
                    applicationIdSuffix = ".full"
                    versionNameSuffix = "-full"
                }
            }
            buildFeatures {
                buildConfig = true
            }
            lint {
                // One lint run from :app (e.g. lintPlayDebug) also covers every library module.
                checkDependencies = true
            }
        }
        configureKotlinAndroid()
        configureSpotless()
        configureDetekt()
        configureModuleGraphCheck()
        configureIcuRegexCheck()
        configureValoLintChecks()
        configureSmsManifestCheck(dimension = DISTRIBUTION, fullFlavor = FULL)
        configureNetworkAccessCheck()
        configureReleaseSigning(flavors = listOf(PLAY, FULL))
    }

    private companion object {
        const val DISTRIBUTION = "distribution"
        const val PLAY = "play"
        const val FULL = "full"
    }
}
