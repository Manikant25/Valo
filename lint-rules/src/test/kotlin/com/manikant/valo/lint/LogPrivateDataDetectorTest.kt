package com.manikant.valo.lint

import com.android.tools.lint.checks.infrastructure.LintDetectorTest
import com.android.tools.lint.checks.infrastructure.TestFile
import com.android.tools.lint.checks.infrastructure.TestLintTask
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Issue

class LogPrivateDataDetectorTest : LintDetectorTest() {

    override fun getDetector(): Detector = LogPrivateDataDetector()

    override fun getIssues(): List<Issue> = listOf(LogPrivateDataDetector.ISSUE)

    // android.util.Log and Money come from the stubs below, so no Android SDK is needed.
    override fun lint(): TestLintTask = super.lint().allowMissingSdk()

    fun testWhatFailedAndTheExceptionClassAreFine() {
        lint().files(
            logStub,
            moneyStub,
            kotlin(
                """
                package com.manikant.valo.feature.home.impl

                import android.util.Log

                fun warmUp(e: Exception, task: Any, count: Int) {
                    Log.w("Home", "Warm-up skipped: ${'$'}{e.javaClass.simpleName}")
                    Log.w("Home", "Task ${'$'}{task::class.java.simpleName} failed after ${'$'}count tries")
                    Log.i("Home", "Ready")
                }
                """,
            ).indented(),
        ).run().expectClean()
    }

    fun testAmountsMessageTextAndExceptionsAreErrors() {
        lint().files(
            logStub,
            moneyStub,
            kotlin(
                """
                package com.manikant.valo.feature.home.impl

                import android.util.Log
                import com.manikant.valo.core.common.money.Money

                class Txn(val merchantName: String)

                fun report(spent: Money, smsBody: String, txn: Txn, e: Exception) {
                    Log.d("Home", "Spent ${'$'}spent")
                    Log.d("Home", "Got " + smsBody)
                    Log.w("Home", "Bad ${'$'}{txn.merchantName}")
                    Log.e("Home", "Failed", e)
                    Log.e("Home", "Failed: ${'$'}{e.message}")
                    println(smsBody)
                    e.printStackTrace()
                }
                """,
            ).indented(),
        ).run().expectErrorCount(7)
    }

    fun testDebugSourcesAreNotChecked() {
        lint().files(
            logStub,
            kotlin(
                "src/debug/kotlin/com/manikant/valo/debug/Playground.kt",
                """
                package com.manikant.valo.debug

                import android.util.Log

                fun show(promptText: String) = Log.d("Playground", promptText)
                """,
            ).indented(),
        ).run().expectClean()
    }

    fun testOtherLogClassesAreIgnored() {
        lint().files(
            kotlin(
                """
                package com.manikant.valo.feature.home.impl

                object Log { fun d(tag: String, message: String) = Unit }

                fun show(smsBody: String) = Log.d("Home", smsBody)
                """,
            ).indented(),
        ).run().expectClean()
    }

    private val logStub: TestFile = java(
        """
        package android.util;

        public final class Log {
            public static int v(String tag, String msg) { return 0; }
            public static int d(String tag, String msg) { return 0; }
            public static int i(String tag, String msg) { return 0; }
            public static int w(String tag, String msg) { return 0; }
            public static int e(String tag, String msg) { return 0; }
            public static int e(String tag, String msg, Throwable tr) { return 0; }
        }
        """,
    ).indented()

    private val moneyStub: TestFile = kotlin(
        """
        package com.manikant.valo.core.common.money

        data class Money(val minor: Long, val currency: String)
        """,
    ).indented()
}
