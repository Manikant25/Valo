package com.manikant.valo.benchmarks

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Frame timing (#41) while flinging Home and Activity with the committed Baseline Profile, as
 * users get them from Play. `frameDurationCpuMs` and `frameOverrunMs` per percentile; jank is an
 * overrun above 0.
 *
 * Run by `python -m evals.harness.device_perf scroll` on the benchmark build, which installs next
 * to the app as `<applicationId>.benchmark` with no data of its own: Home shows what an empty
 * ledger shows, and Activity (A-01) is still an empty shell, so these measure the screens'
 * structure, not a long list.
 */
@RunWith(AndroidJUnit4::class)
class ScrollBenchmark {

    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun homeScroll() = scroll(setup = { startAndWaitForHome() }, tag = HOME_TAG)

    @Test
    fun activityScroll() = scroll(setup = { openScreen(ACTIVITY_LINK, ACTIVITY_TAG) }, tag = ACTIVITY_TAG)

    private fun scroll(setup: androidx.benchmark.macro.MacrobenchmarkScope.() -> Unit, tag: String) =
        rule.measureRepeated(
            packageName = TARGET_APP_ID,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = CompilationMode.Partial(BaselineProfileMode.UseIfAvailable),
            iterations = ITERATIONS,
            startupMode = StartupMode.WARM,
            setupBlock = { setup() },
        ) {
            val screen = device.findObject(By.res(tag)) ?: error("No $tag on screen")
            // Keep gestures off the system edges (back and the gesture bar).
            screen.setGestureMargin(device.displayWidth / GESTURE_MARGIN_DIVISOR)
            repeat(FLINGS) {
                screen.fling(Direction.DOWN)
                device.waitForIdle()
            }
            screen.fling(Direction.UP)
            device.waitForIdle()
        }

    private companion object {
        const val ITERATIONS = 5
        const val FLINGS = 3
        const val GESTURE_MARGIN_DIVISOR = 5
    }
}
