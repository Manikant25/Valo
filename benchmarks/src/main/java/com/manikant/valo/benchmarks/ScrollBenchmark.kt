package com.manikant.valo.benchmarks

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Frame timing (#41) with the committed Baseline Profile, as users get it from Play:
 * `frameDurationCpuMs` and `frameOverrunMs` per percentile; jank is an overrun above 0.
 *
 * - [tabSwitch]: Home → Activity → Plan → Accounts → Home through the bottom bar (or the rail on
 *   a wide screen). Always draws, whatever the ledger holds.
 * - [homeScroll]: flings Home. Skipped when Home has nothing to scroll: the benchmark build
 *   installs next to the app as `<applicationId>.benchmark` with an empty ledger, and an empty
 *   Home fits the screen, so a fling draws no frame. Activity (A-01) is still an empty shell, so
 *   it is only measured as a tab here.
 *
 * Run by `python -m evals.harness.device_perf scroll`.
 */
@RunWith(AndroidJUnit4::class)
class ScrollBenchmark {

    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun tabSwitch() = measure {
        TABS.forEach { label ->
            val tab = device.wait(Until.findObject(By.text(label)), UI_TIMEOUT_MILLIS) ?: error("No $label tab")
            tab.click()
            device.waitForIdle()
        }
    }

    @Test
    fun homeScroll() {
        assumeTrue("Home has nothing to scroll (an empty ledger)", homeScrolls())
        measure {
            val home = device.findObject(By.res(HOME_TAG)) ?: error("No Home on screen")
            // Keep gestures off the system edges (back and the gesture bar).
            home.setGestureMargin(device.displayWidth / GESTURE_MARGIN_DIVISOR)
            repeat(FLINGS) {
                home.fling(Direction.DOWN)
                device.waitForIdle()
            }
            home.fling(Direction.UP)
            device.waitForIdle()
        }
    }

    private fun measure(block: MacrobenchmarkScope.() -> Unit) = rule.measureRepeated(
        packageName = TARGET_APP_ID,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(BaselineProfileMode.UseIfAvailable),
        iterations = ITERATIONS,
        startupMode = StartupMode.WARM,
        setupBlock = { startAndWaitForHome() },
        measureBlock = block,
    )

    /** Opens the app once and tries a short scroll on Home: false when it doesn't move. */
    private fun homeScrolls(): Boolean {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.executeShellCommand("am start -W -n $TARGET_APP_ID/com.manikant.valo.MainActivity")
        val home = device.wait(Until.findObject(By.res(HOME_TAG)), UI_TIMEOUT_MILLIS) ?: return false
        home.setGestureMargin(device.displayWidth / GESTURE_MARGIN_DIVISOR)
        return home.scroll(Direction.DOWN, PROBE_SCROLL)
    }

    private companion object {
        const val ITERATIONS = 5
        const val FLINGS = 3
        const val GESTURE_MARGIN_DIVISOR = 5
        const val UI_TIMEOUT_MILLIS = 10_000L
        const val PROBE_SCROLL = 0.2f
        val TABS = listOf("Activity", "Plan", "Accounts", "Home")
    }
}
