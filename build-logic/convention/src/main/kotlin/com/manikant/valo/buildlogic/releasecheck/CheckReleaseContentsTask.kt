package com.manikant.valo.buildlogic.releasecheck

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

/** Checks one release variant's APKs against [ReleaseContentRules]. */
@CacheableTask
abstract class CheckReleaseContentsTask : DefaultTask() {

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val apkDirectory: DirectoryProperty

    @get:Internal
    abstract val artifactsLoader: Property<BuiltArtifactsLoader>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val artifacts = checkNotNull(artifactsLoader.get().load(apkDirectory.get())) { "No APK in $apkDirectory" }
        val problems = artifacts.elements.flatMap { element ->
            val apk = File(element.outputFile)
            ZipFile(apk).use { zip ->
                val entries = zip.entries().toList()
                val dex = entries.filter { it.name.endsWith(".dex") }
                    .associate { it.name to zip.getInputStream(it).use { input -> input.readBytes() } }
                ReleaseContentRules.check(entries.map { it.name }, dex).map { "${apk.name}: $it" }
            }
        }
        if (problems.isNotEmpty()) {
            throw GradleException(
                "Release APK has debug-only content, logging or the wrong runtime libraries:\n" +
                    problems.joinToString("\n") {
                        "  - $it"
                    },
            )
        }
        report.get().asFile.writeText("OK\n")
    }
}

/**
 * Registers `checkReleaseContents<Variant>` for each release variant of `:app` (playRelease,
 * fullRelease) and an aggregate `checkReleaseContents`. Each builds the variant's
 * APK, so it is not part of `check`; CI runs it on its own.
 */
fun Project.configureReleaseContentCheck() {
    val aggregate = tasks.register("checkReleaseContents") {
        group = "verification"
        description =
            "Checks that release APKs contain no developer screens, playground, fixtures, logging or 32-bit LiteRT libraries."
    }
    val components = extensions.getByType<ApplicationAndroidComponentsExtension>()
    components.onVariants(components.selector().withBuildType("release")) { variant ->
        val taskName = "checkReleaseContents" + variant.name.replaceFirstChar(Char::uppercaseChar)
        val variantTask = tasks.register<CheckReleaseContentsTask>(taskName) {
            group = "verification"
            description = "Checks the ${variant.name} APK for debug-only content and its runtime libraries."
            apkDirectory.set(variant.artifacts.get(SingleArtifact.APK))
            artifactsLoader.set(variant.artifacts.getBuiltArtifactsLoader())
            report.set(layout.buildDirectory.file("reports/release-contents/${variant.name}.txt"))
        }
        aggregate.configure { dependsOn(variantTask) }
    }
}
