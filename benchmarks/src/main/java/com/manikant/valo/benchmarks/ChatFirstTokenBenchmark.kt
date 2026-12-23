package com.manikant.valo.benchmarks

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMacrobenchmarkApi
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.TraceSectionMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The chat's time to first token through the UI (#41): types a question, taps send, and waits
 * for the answer to end. The app marks the time from the send to the first answer text, and to
 * the end of the answer, as async trace sections (`ChatTrace` in `:features:assistant:impl`),
 * read here with [TraceSectionMetric].
 *
 * Needs the on-device model, which only debug builds carry for now, so it runs against the debug
 * app: `python -m evals.harness.device_perf first-token` passes
 * `androidx.benchmark.suppressErrors=DEBUGGABLE`. Inference is native code in the `:llm` process,
 * so a debuggable app mostly slows the Kotlin around it; read the numbers as an upper bound.
 * [CompilationMode.Ignore] leaves the installed app as it is (no reinstall, no profile reset), and
 * no iteration kills the app, so the model stays loaded after the first: iteration 1 includes the
 * load. The question is a synthetic one; the answer is from whatever ledger the app holds.
 */
@RunWith(AndroidJUnit4::class)
class ChatFirstTokenBenchmark {

    @get:Rule
    val rule = MacrobenchmarkRule()

    @OptIn(ExperimentalMetricApi::class, ExperimentalMacrobenchmarkApi::class)
    @Test
    fun firstToken() = rule.measureRepeated(
        packageName = TARGET_APP_ID,
        metrics = listOf(
            TraceSectionMetric(FIRST_TOKEN, TraceSectionMetric.Mode.First),
            TraceSectionMetric(ANSWER, TraceSectionMetric.Mode.First),
        ),
        compilationMode = CompilationMode.Ignore(),
        iterations = iterations(),
        startupMode = null,
        setupBlock = {
            openScreen(ASSISTANT_LINK, ASSISTANT_TAG)
            // A fresh chat each time, so the question isn't a follow-up.
            device.findObject(By.desc(NEW_CHAT))?.click()
            device.wait(Until.hasObject(By.res(INPUT_TAG).enabled(true)), MODEL_TIMEOUT_MILLIS)
        },
    ) {
        val input = device.wait(Until.findObject(By.res(INPUT_TAG).enabled(true)), MODEL_TIMEOUT_MILLIS)
            ?: error("The chat's input isn't enabled: is the model on the phone?")
        input.text = question()
        device.wait(Until.findObject(By.res(SEND_TAG).enabled(true)), UI_TIMEOUT_MILLIS)?.click()
            ?: error("Send didn't enable")
        device.wait(Until.hasObject(By.res(STOP_TAG)), UI_TIMEOUT_MILLIS)
        check(device.wait(Until.gone(By.res(STOP_TAG)), MODEL_TIMEOUT_MILLIS)) {
            "The answer didn't end within $MODEL_TIMEOUT_MILLIS ms"
        }
    }

    private companion object {
        const val FIRST_TOKEN = "ValoChatFirstToken"
        const val ANSWER = "ValoChatAnswer"
        const val ASSISTANT_LINK = "valo://assistant"
        const val ASSISTANT_TAG = "assistant"
        const val INPUT_TAG = "chat_input"
        const val SEND_TAG = "chat_send"
        const val STOP_TAG = "chat_stop"
        const val NEW_CHAT = "New chat"
        const val DEFAULT_ITERATIONS = 5
        const val UI_TIMEOUT_MILLIS = 5_000L
        const val MODEL_TIMEOUT_MILLIS = 120_000L
        const val DEFAULT_QUESTION = "How much did I spend this month?"

        fun arguments() = InstrumentationRegistry.getArguments()

        /** `-e valoIterations N`; 5 by default. */
        fun iterations(): Int = arguments().getString("valoIterations")?.toIntOrNull() ?: DEFAULT_ITERATIONS

        /** `-e valoQuestion "…"`; a plain spend question by default. */
        fun question(): String = arguments().getString("valoQuestion") ?: DEFAULT_QUESTION
    }
}
