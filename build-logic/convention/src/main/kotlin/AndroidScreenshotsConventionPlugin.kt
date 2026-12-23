import com.android.build.api.dsl.LibraryExtension
import com.manikant.valo.buildlogic.library
import com.manikant.valo.buildlogic.libs
import com.manikant.valo.buildlogic.pluginId
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies
import org.gradle.kotlin.dsl.withType

/**
 * `valo.android.screenshots`: JVM screenshot tests of a module's `@ValoPreviews`, light and dark,
 * with Roborazzi on Robolectric (APP_SPEC §11). Apply to a Compose library module, then add one
 * test class (see `ValoPreviewScreenshots` in `:core:screenshot-testing`). Goldens live in the
 * module's `src/test/screenshots/`.
 *
 * - `./gradlew recordRoborazziDebug` writes the goldens (after a deliberate UI change).
 * - `./gradlew verifyRoborazziDebug` fails when a screen no longer matches its golden (CI).
 * - A plain `testDebugUnitTest` renders the previews but compares nothing, so it stays quick.
 */
class AndroidScreenshotsConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply(libs.pluginId("roborazzi"))

        pluginManager.withPlugin("com.android.library") {
            extensions.configure<LibraryExtension> {
                // Robolectric needs the merged resources (strings, fonts) to draw the screens.
                testOptions.unitTests.isIncludeAndroidResources = true
            }
        }

        tasks.withType<Test>().configureEach {
            // Draw through Robolectric's hardware renderer, as a phone does: the default software
            // copy can miss a frame's layers and leave a blank capture, and drops shadows.
            systemProperty("robolectric.pixelCopyRenderMode", "hardware")
        }

        dependencies {
            add("testImplementation", project(":core:screenshot-testing"))
            add("debugImplementation", libs.library("androidx-compose-ui-test-manifest"))
        }
    }
}
