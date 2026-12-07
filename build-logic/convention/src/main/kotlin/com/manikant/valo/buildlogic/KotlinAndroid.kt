package com.manikant.valo.buildlogic

import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension

internal val JAVA_VERSION = JavaVersion.VERSION_17

/**
 * Kotlin compiler settings shared by every Android module. AGP 9 compiles Kotlin itself
 * (built-in Kotlin), so there is no separate `org.jetbrains.kotlin.android` plugin to apply.
 */
internal fun Project.configureKotlinAndroid() {
    extensions.configure<KotlinAndroidProjectExtension> {
        compilerOptions {
            jvmTarget.set(JvmTarget.fromTarget(JAVA_VERSION.toString()))
        }
    }
}
