import com.manikant.valo.buildlogic.configureSpotless
import com.manikant.valo.buildlogic.regioncheck.configureRegionNeutralCheck
import org.gradle.api.Plugin
import org.gradle.api.Project

/**
 * `valo.root`: the root project. Formats the files that belong to no module: the root build
 * scripts and the `build-logic` included build (which can't apply its own convention plugins).
 * Registers `checkRegionNeutral`, which reads every core and domain module's sources.
 */
class RootConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        check(this == rootProject) { "valo.root must be applied to the root project only" }
        configureSpotless(
            kotlinTargets = listOf("build-logic/**/*.kt"),
            gradleTargets = listOf("*.gradle.kts", "build-logic/**/*.gradle.kts"),
        )
        configureRegionNeutralCheck()
    }
}
