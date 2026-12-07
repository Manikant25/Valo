package com.manikant.valo.benchmarks

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Records the cold-start journey into a Baseline Profile (and a Startup Profile, used for DEX
 * layout). Regenerate after changing anything on the startup path:
 *
 * ```
 * ./gradlew :app:generateBaselineProfile
 * ```
 *
 * Needs a connected API 33+ emulator or phone. The result is written to
 * `app/src/main/generated/baselineProfiles/` and should be committed.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun startup() = rule.collect(
        packageName = TARGET_APP_ID,
        includeInStartupProfile = true,
    ) {
        startAndWaitForHome()
    }
}
