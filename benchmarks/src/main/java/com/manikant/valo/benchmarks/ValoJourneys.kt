package com.manikant.valo.benchmarks

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until

/** Application ID of the app variant under test, passed in by `:benchmarks/build.gradle.kts`. */
val TARGET_APP_ID: String
    get() = InstrumentationRegistry.getArguments().getString("targetAppId")
        ?: error("targetAppId instrumentation argument is missing")

private const val HOME_TIMEOUT_MILLIS = 5_000L
private const val HOME_TAG = "home"

/** Cold start from the launcher until Home's content is on screen. */
fun MacrobenchmarkScope.startAndWaitForHome() {
    pressHome()
    startActivityAndWait()
    // Home's root has testTag "home", exposed as a resource ID (testTagsAsResourceId).
    check(device.wait(Until.hasObject(By.res(HOME_TAG)), HOME_TIMEOUT_MILLIS)) {
        "Home did not appear within $HOME_TIMEOUT_MILLIS ms"
    }
}
