package com.manikant.valo.buildlogic.smscheck

import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.register

/** Checks one variant's merged manifest against [SmsManifestRules]. */
@CacheableTask
abstract class CheckSmsPermissionsTask : DefaultTask() {

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mergedManifest: RegularFileProperty

    /** `true` for the `full` flavor. */
    @get:Input
    abstract val smsAllowed: Property<Boolean>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val violations = SmsManifestRules.check(mergedManifest.get().asFile.readText(), smsAllowed.get())
        if (violations.isNotEmpty()) {
            throw GradleException("SMS manifest rules broken:\n" + violations.joinToString("\n") { "  - $it" })
        }
        report.get().asFile.writeText("OK\n")
    }
}

/**
 * Registers `checkSmsPermissions<Variant>` for every app variant, an aggregate
 * `checkSmsPermissions`, and hooks the aggregate into `check`. [fullFlavor] is the flavor that
 * may (and must) hold the SMS permissions.
 */
internal fun Project.configureSmsManifestCheck(dimension: String, fullFlavor: String) {
    val aggregate = tasks.register("checkSmsPermissions") {
        group = "verification"
        description = "Checks that only the $fullFlavor flavor's merged manifest has SMS permissions."
    }
    extensions.getByType<ApplicationAndroidComponentsExtension>().onVariants { variant ->
        val flavor = variant.productFlavors.firstOrNull { it.first == dimension }?.second
        val taskName = "checkSmsPermissions" + variant.name.replaceFirstChar(Char::uppercaseChar)
        val variantTask = tasks.register<CheckSmsPermissionsTask>(taskName) {
            group = "verification"
            description = "Checks the SMS permissions in the ${variant.name} merged manifest."
            mergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
            smsAllowed.set(flavor == fullFlavor)
            report.set(layout.buildDirectory.file("reports/sms-permissions/${variant.name}.txt"))
        }
        aggregate.configure { dependsOn(variantTask) }
    }
    tasks.matching { it.name == "check" }.configureEach { dependsOn(aggregate) }
}
