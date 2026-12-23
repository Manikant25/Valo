// Software bill of materials for the release builds (APP_SPEC §11), used by the Security workflow:
//   ./gradlew :app:cyclonedxDirectBom --init-script .github/sbom/cyclonedx.init.gradle.kts
// writes app/build/reports/cyclonedx-direct/bom.{json,xml}. An init script, so the build itself
// needs no plugin: the SBOM covers what ships, the play and full release runtime classpaths of :app.
import org.cyclonedx.gradle.CyclonedxDirectTask
import org.cyclonedx.gradle.CyclonedxPlugin

initscript {
    repositories {
        gradlePluginPortal()
    }
    dependencies {
        classpath("org.cyclonedx.bom:org.cyclonedx.bom.gradle.plugin:3.6.1")
    }
}

rootProject {
    // Init scripts also run for included builds (build-logic), which ship nothing.
    if (findProject(":app") == null) return@rootProject
    apply<CyclonedxPlugin>()
    project(":app") {
        tasks.withType<CyclonedxDirectTask>().configureEach {
            includeConfigs = listOf("(play|full)ReleaseRuntimeClasspath")
        }
    }
}
