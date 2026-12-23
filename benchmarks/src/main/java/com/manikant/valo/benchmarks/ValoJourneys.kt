package com.manikant.valo.benchmarks

import android.content.Intent
import android.net.Uri
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until

/** Application ID of the app variant under test, passed in by `:benchmarks/build.gradle.kts`. */
val TARGET_APP_ID: String
    get() = InstrumentationRegistry.getArguments().getString("targetAppId")
        ?: error("targetAppId instrumentation argument is missing")

private const val HOME_TIMEOUT_MILLIS = 5_000L
const val HOME_TAG = "home"
const val ACTIVITY_TAG = "activity"
const val ACTIVITY_LINK = "valo://activity"
private const val SCREEN_TIMEOUT_MILLIS = 10_000L

/** Cold start from the launcher until Home's content is on screen. */
fun MacrobenchmarkScope.startAndWaitForHome() {
    pressHome()
    startActivityAndWait()
    // Home's root has testTag "home", exposed as a resource ID (testTagsAsResourceId).
    check(device.wait(Until.hasObject(By.res(HOME_TAG)), HOME_TIMEOUT_MILLIS)) {
        "Home did not appear within $HOME_TIMEOUT_MILLIS ms"
    }
}

/**
 * Opens the screen at [link] (a `valo://` address, read only from intents naming MainActivity)
 * and waits until [tag] is on screen.
 */
fun MacrobenchmarkScope.openScreen(link: String, tag: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link)).setClassName(packageName, "com.manikant.valo.MainActivity")
    startActivityAndWait(intent)
    check(device.wait(Until.hasObject(By.res(tag)), SCREEN_TIMEOUT_MILLIS)) {
        "$tag did not appear within $SCREEN_TIMEOUT_MILLIS ms"
    }
}
