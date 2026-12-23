package com.manikant.valo.benchmarks

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Cold-start timing (time to initial and full display) under three compilation modes:
 * - [startupNoCompilation]: worst case, like the first launch after install without profiles
 * - [startupBaselineProfile]: what users get from Play with the committed Baseline Profile
 * - [startupFullCompilation]: upper bound
 *
 * ```
 * ./gradlew :benchmarks:connectedPlayBenchmarkReleaseAndroidTest
 * ```
 *
 * Run on a real phone for numbers that mean anything; emulator results are indicative only.
 * `python -m evals.harness.device_perf startup` runs it and checks the PROJECT §11 targets on
 * `timeToInitialDisplayMs` (median, Baseline Profile): under 1.5 s, or 2.5 s on a phone with
 * 4 GB of RAM or less.
 */
@RunWith(AndroidJUnit4::class)
class StartupBenchmark {

    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun startupNoCompilation() = startup(CompilationMode.None())

    @Test
    fun startupBaselineProfile() = startup(CompilationMode.Partial(BaselineProfileMode.Require))

    @Test
    fun startupFullCompilation() = startup(CompilationMode.Full())

    private fun startup(compilationMode: CompilationMode) = rule.measureRepeated(
        packageName = TARGET_APP_ID,
        metrics = listOf(StartupTimingMetric()),
        compilationMode = compilationMode,
        iterations = ITERATIONS,
        startupMode = StartupMode.COLD,
        setupBlock = { pressHome() },
    ) {
        startAndWaitForHome()
    }

    private companion object {
        const val ITERATIONS = 10
    }
}
