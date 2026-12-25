package com.manikant.valo.buildlogic.networkcheck

import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.BuiltArtifactsLoader
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.register
import java.io.File
import java.util.zip.ZipFile

/** Checks one release variant's merged manifest and APKs against [NetworkAccessRules]. */
@CacheableTask
abstract class CheckNetworkAccessTask : DefaultTask() {

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mergedManifest: RegularFileProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val apkDirectory: DirectoryProperty

    /** `ModelHosts.kt`, the model download's allow-list: the hosts Valo may contact. */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val modelHosts: RegularFileProperty

    /** `RateHosts.kt`, the daily exchange-rate download's host. */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val rateHosts: RegularFileProperty

    @get:Internal
    abstract val artifactsLoader: Property<BuiltArtifactsLoader>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val problems = NetworkAccessRules.checkManifest(mergedManifest.get().asFile.readText()).map { "manifest: $it" }
            .toMutableList()
        val contacted = NetworkAccessRules.contactedHosts(
            modelHosts.get().asFile.readText(),
            rateHosts.get().asFile.readText(),
        )
        val artifacts = checkNotNull(artifactsLoader.get().load(apkDirectory.get())) { "No APK in $apkDirectory" }
        val hosts = sortedSetOf<String>()
        artifacts.elements.forEach { element ->
            val apk = File(element.outputFile)
            ZipFile(apk).use { zip ->
                val binaries = zip.entries().toList().filter { it.name.endsWith(".dex") || it.name.endsWith(".so") }
                    .associate { it.name to zip.getInputStream(it).use { input -> input.readBytes() } }
                problems += NetworkAccessRules.checkDex(binaries, contacted).map { "${apk.name}: $it" }
                NetworkAccessRules.urls(binaries).values.flatten().forEach { (scheme, host) ->
                    hosts +=
                        "$scheme://$host"
                }
            }
        }
        if (problems.isNotEmpty()) {
            throw GradleException("Network audit failed:\n" + problems.joinToString("\n") { "  - $it" })
        }
        val summary = buildString {
            appendLine("OK")
            appendLine("Allowed to contact: ${contacted.joinToString()}")
            appendLine("URL hosts in the dex files and native libraries:")
            hosts.forEach { appendLine("  $it") }
        }
        report.get().asFile.writeText(summary)
    }
}

/**
 * Registers `checkNetworkAccess<Variant>` for each release variant of `:app` and an aggregate
 * `checkNetworkAccess`. Each builds the variant's APK, so it is not part of `check`; CI runs it
 * next to `checkReleaseContents`, which builds the same APKs.
 */
internal fun Project.configureNetworkAccessCheck() {
    val aggregate = tasks.register("checkNetworkAccess") {
        group = "verification"
        description = "Network audit: release manifests and the hosts named in release dex files."
    }
    val components = extensions.getByType<ApplicationAndroidComponentsExtension>()
    components.onVariants(components.selector().withBuildType("release")) { variant ->
        val taskName = "checkNetworkAccess" + variant.name.replaceFirstChar(Char::uppercaseChar)
        val variantTask = tasks.register<CheckNetworkAccessTask>(taskName) {
            group = "verification"
            description = "Network audit of the ${variant.name} manifest and APK."
            mergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
            apkDirectory.set(variant.artifacts.get(SingleArtifact.APK))
            artifactsLoader.set(variant.artifacts.getBuiltArtifactsLoader())
            modelHosts.set(rootProject.layout.projectDirectory.file(MODEL_HOSTS))
            rateHosts.set(rootProject.layout.projectDirectory.file(RATE_HOSTS))
            report.set(layout.buildDirectory.file("reports/network-access/${variant.name}.txt"))
        }
        aggregate.configure { dependsOn(variantTask) }
    }
}

private const val MODEL_HOSTS = "ai/modelstore/src/main/kotlin/com/manikant/valo/ai/modelstore/ModelHosts.kt"
private const val RATE_HOSTS = "core/data/src/main/java/com/manikant/valo/core/data/fx/RateHosts.kt"
