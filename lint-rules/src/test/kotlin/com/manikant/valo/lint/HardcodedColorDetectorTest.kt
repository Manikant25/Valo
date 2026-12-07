package com.manikant.valo.lint

import com.android.tools.lint.checks.infrastructure.LintDetectorTest
import com.android.tools.lint.checks.infrastructure.TestFile
import com.android.tools.lint.checks.infrastructure.TestLintTask
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Issue

class HardcodedColorDetectorTest : LintDetectorTest() {

    override fun getDetector(): Detector = HardcodedColorDetector()

    override fun getIssues(): List<Issue> = listOf(HardcodedColorDetector.ISSUE)

    // The detector reads source text and namespaces only, so the tests don't need an Android SDK.
    override fun lint(): TestLintTask = super.lint().allowMissingSdk()

    fun testColorHexLiteralInFeatureModuleIsAnError() {
        lint().files(
            moduleManifest(FEATURE_NAMESPACE),
            composeColorStub,
            kotlin(
                """
                package com.manikant.valo.feature.home.impl

                import androidx.compose.ui.graphics.Color

                val brand = Color(0xFFB87333)
                """,
            ).indented(),
        ).run().expect(
            """
            src/com/manikant/valo/feature/home/impl/test.kt:5: Error: Hard-coded colour 0xFFB87333: use a ValoTheme.colors role. Raw colours belong in :core:designsystem. [ValoHardcodedColor]
            val brand = Color(0xFFB87333)
                        ~~~~~~~~~~~~~~~~~
            1 errors, 0 warnings
            """,
        )
    }

    fun testHexStringsInKotlinAndJavaAreErrors() {
        lint().files(
            moduleManifest(FEATURE_NAMESPACE),
            kotlin(
                """
                package com.manikant.valo.feature.home.impl

                const val ACCENT = "#B87333"
                val scrim = "#66000000"
                """,
            ).indented(),
            java(
                """
                package com.manikant.valo.feature.home.impl;

                class Colors {
                    static int accent() { return android.graphics.Color.parseColor("#B87333"); }
                }
                """,
            ).indented(),
        ).run().expectErrorCount(3)
    }

    fun testHexColorsInResourcesAreErrors() {
        lint().files(
            moduleManifest(FEATURE_NAMESPACE),
            xml(
                "res/values/colors.xml",
                """
                <resources>
                    <color name="accent">#B87333</color>
                    <color name="ok">@android:color/white</color>
                </resources>
                """,
            ).indented(),
            xml(
                "res/drawable/dot.xml",
                """
                <shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="oval">
                    <solid android:color="#FFF" />
                </shape>
                """,
            ).indented(),
        ).run().expectErrorCount(2)
    }

    fun testOtherColoursAndStringsAreFine() {
        lint().files(
            moduleManifest(FEATURE_NAMESPACE),
            composeColorStub,
            kotlin(
                """
                package com.manikant.valo.feature.home.impl

                import androidx.compose.ui.graphics.Color

                val fromFloats = Color(0.5f, 0.5f, 0.5f)
                val decimal = Color(4290295603)
                val issue = "#12"
                val hashtag = "#budget"
                val notOnlyAColour = "Colour #B87333 is bronze"
                """,
            ).indented(),
        ).run().expectClean()
    }

    fun testDesignSystemMayHoldRawColours() {
        lint().files(
            moduleManifest(DESIGN_SYSTEM_NAMESPACE),
            composeColorStub,
            kotlin(
                """
                package com.manikant.valo.core.designsystem.theme

                import androidx.compose.ui.graphics.Color

                internal object ValoPalette {
                    val Bronze500 = Color(0xFFB87333)
                    const val HEX = "#B87333"
                }
                """,
            ).indented(),
            xml(
                "res/values/valo_brand_colors.xml",
                """
                <resources>
                    <color name="valo_canvas">#FAF8F4</color>
                </resources>
                """,
            ).indented(),
        ).run().expectClean()
    }

    fun testSuppressionIsHonoured() {
        lint().files(
            moduleManifest(FEATURE_NAMESPACE),
            composeColorStub,
            kotlin(
                """
                package com.manikant.valo.feature.home.impl

                import androidx.compose.ui.graphics.Color

                @Suppress("ValoHardcodedColor")
                val debugOnly = Color(0xFFFF00FF)
                """,
            ).indented(),
        ).run().expectClean()
    }

    private fun moduleManifest(namespace: String): TestFile = manifest(
        """
        <manifest xmlns:android="http://schemas.android.com/apk/res/android" package="$namespace" />
        """,
    ).indented()

    private companion object {
        const val FEATURE_NAMESPACE = "com.manikant.valo.feature.home.impl"
        const val DESIGN_SYSTEM_NAMESPACE = "com.manikant.valo.core.designsystem"

        /** Just enough of Compose's `Color` for the test sources to resolve. */
        val composeColorStub: TestFile = kotlin(
            """
            package androidx.compose.ui.graphics

            @JvmInline
            value class Color(val value: ULong)

            fun Color(color: Long): Color = Color(color.toULong())

            fun Color(red: Float, green: Float, blue: Float): Color = Color(0L)
            """,
        ).indented()
    }
}
