package com.manikant.valo.buildlogic

import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType

/**
 * Release signing and the beta version code, read from Gradle properties or environment variables
 * so no key, password or path is ever in the repository (APP_SPEC §11: `play` and `full` are
 * signed separately).
 *
 * For each flavor, `valo.signing.<flavor>.storeFile`, `.storePassword`, `.keyAlias` and
 * `.keyPassword` (Gradle properties, e.g. in `~/.gradle/gradle.properties`), or the environment
 * variables `VALO_<FLAVOR>_STORE_FILE`, `_STORE_PASSWORD`, `_KEY_ALIAS` and `_KEY_PASSWORD` (the beta
 * workflow's secrets). When none of a flavor's four is set, its release build stays unsigned, as
 * before; when only some are, the build fails and names the missing ones.
 *
 * `valo.versionCode` (or `VALO_VERSION_CODE`) overrides every variant's version code, so each beta
 * build installs over the last one and Play accepts it.
 */
internal fun Project.configureReleaseSigning(flavors: List<String>) {
    val signed = flavors.mapNotNull { flavor -> signingFor(flavor)?.let { flavor to it } }.toMap()
    extensions.configure<ApplicationExtension> {
        signed.forEach { (flavor, values) ->
            signingConfigs.create("${flavor}Release") {
                storeFile = file(values.storeFile)
                storePassword = values.storePassword
                keyAlias = values.keyAlias
                keyPassword = values.keyPassword
            }
        }
    }
    val components = extensions.getByType<ApplicationAndroidComponentsExtension>()
    components.onVariants(components.selector().withBuildType("release")) { variant ->
        val flavor = variant.flavorName ?: return@onVariants
        if (flavor in signed) {
            val android = extensions.getByType<ApplicationExtension>()
            variant.signingConfig.setConfig(android.signingConfigs.getByName("${flavor}Release"))
        }
    }
    val versionCode = setting("valo.versionCode", "VALO_VERSION_CODE")?.let {
        it.toIntOrNull()?.takeIf { code -> code > 0 }
            ?: throw GradleException("valo.versionCode must be a positive whole number, not $it")
    }
    if (versionCode != null) {
        components.onVariants { variant -> variant.outputs.forEach { it.versionCode.set(versionCode) } }
    }
}

private class SigningValues(
    val storeFile: String,
    val storePassword: String,
    val keyAlias: String,
    val keyPassword: String,
)

/** Each signing value's Gradle property suffix and environment variable suffix. */
private val SIGNING_KEYS = mapOf(
    "storeFile" to "STORE_FILE",
    "storePassword" to "STORE_PASSWORD",
    "keyAlias" to "KEY_ALIAS",
    "keyPassword" to "KEY_PASSWORD",
)

private fun Project.signingFor(flavor: String): SigningValues? {
    val values = SIGNING_KEYS.map { (key, env) ->
        key to setting("valo.signing.$flavor.$key", "VALO_${flavor.uppercase()}_$env").orEmpty()
    }.toMap()
    val missing = values.filterValues { it.isEmpty() }.keys
    if (missing.size == values.size) return null
    if (missing.isNotEmpty()) {
        throw GradleException(
            "Release signing for $flavor is incomplete: set ${missing.joinToString { "valo.signing.$flavor.$it" }}",
        )
    }
    return SigningValues(
        storeFile = values.getValue("storeFile"),
        storePassword = values.getValue("storePassword"),
        keyAlias = values.getValue("keyAlias"),
        keyPassword = values.getValue("keyPassword"),
    )
}

private fun Project.setting(property: String, environment: String): String? =
    providers.gradleProperty(property).orElse(providers.environmentVariable(environment)).orNull
