package com.manikant.valo

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.animation.doOnEnd
import androidx.core.graphics.drawable.toDrawable
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.splashscreen.SplashScreenViewProvider
import com.manikant.valo.core.designsystem.component.LocalPrivacyMode
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.designsystem.util.isReduceMotionEnabled
import com.manikant.valo.core.ui.money.LocalNumberingStyle
import com.manikant.valo.core.ui.money.defaultNumberingStyle
import com.manikant.valo.feature.assistant.api.ScamCheckRoute
import com.manikant.valo.navigation.ValoDeepLinks
import com.manikant.valo.shell.ValoApp
import com.manikant.valo.startup.StartupViewModel
import com.manikant.valo.theme.DisplayPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel

class MainActivity : ComponentActivity() {

    private val startupViewModel: StartupViewModel by viewModel()
    private val displayPreferences: DisplayPreferences by inject()

    /** A message shared to Valo (W-03) that scam check hasn't opened yet. */
    private val sharedText = MutableStateFlow<String?>(null)

    /** The screen a `valo://` address asked for (the widget, W-01; app shortcuts, W-02), not opened yet. */
    private val deepLink = MutableStateFlow<Any?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        // Only a fresh start: after a configuration change the screen it opened is already there.
        if (savedInstanceState == null) {
            sharedText.value = intent.sharedText()
            deepLink.value = intent.deepLinkRoute()
        }

        // Read here, not lazily in the condition, so the startup tasks begin before the first frame.
        val isReady = startupViewModel.isReady
        splashScreen.setKeepOnScreenCondition { !isReady.value }
        splashScreen.setOnExitAnimationListener(::animateSplashExit)

        enableEdgeToEdge()
        setContent {
            ValoTheme(themeMode = displayPreferences.themeMode) {
                WindowFollowsTheme()
                val privacyMode by displayPreferences.privacyMode.collectAsState()
                val storedNumbering by displayPreferences.numberingStyle.collectAsState()
                val numbering = storedNumbering ?: defaultNumberingStyle(LocalConfiguration.current.locales[0])
                CompositionLocalProvider(
                    LocalPrivacyMode provides privacyMode,
                    LocalNumberingStyle provides numbering,
                ) {
                    val shared by sharedText.collectAsState()
                    val link by deepLink.collectAsState()
                    ValoApp(
                        sharedText = shared,
                        onSharedTextOpened = { sharedText.value = null },
                        deepLink = link,
                        onDeepLinkOpened = { deepLink.value = null },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.sharedText()?.let { sharedText.value = it }
        intent.deepLinkRoute()?.let { deepLink.value = it }
    }

    /** The route of a `valo://` address in the deep-link table (W-01, W-02), or `null`. */
    private fun Intent.deepLinkRoute(): Any? =
        takeIf { it.action == Intent.ACTION_VIEW }?.let { ValoDeepLinks.resolve(it.dataString) }

    /** The text of a plain-text share (W-03: "Check for scam"), cut to what scam check takes. */
    private fun Intent.sharedText(): String? = takeIf { it.action == Intent.ACTION_SEND && it.type == "text/plain" }
        ?.getCharSequenceExtra(Intent.EXTRA_TEXT)
        ?.toString()
        ?.take(ScamCheckRoute.MAX_LENGTH)
        ?.takeIf { it.isNotBlank() }

    /**
     * The window background and system bar icons come from the platform's night mode, which only
     * matches the device setting. When the user picks Light or Dark in Valo, repaint both from the
     * resolved theme, so the bars stay readable and transitions never show the other canvas.
     */
    @Composable
    private fun WindowFollowsTheme() {
        val colors = ValoTheme.colors
        val dark = colors.isDark
        val canvas = colors.background.canvas.toArgb()
        DisposableEffect(dark, canvas) {
            val barStyle = if (dark) {
                SystemBarStyle.dark(Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
            }
            enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
            window.setBackgroundDrawable(canvas.toDrawable())
            onDispose {}
        }
    }

    /**
     * Valo slides up and fades while the splash background fades into Home (motion.slow, 400 ms,
     * emphasized decelerate). With system animations off, the splash is removed at once.
     * The full "uncurl into the Home header" transition comes with the Home header in S3.
     *
     * The system can show the splash without an icon (launch from a notification, a deep link or
     * `am start`, and solid-colour splashes on Android 13+). Then only the background fades.
     */
    private fun animateSplashExit(provider: SplashScreenViewProvider) {
        if (isReduceMotionEnabled()) {
            provider.remove()
            return
        }
        val root: View = provider.view
        val icon: View? = provider.iconViewOrNull()
        val animators = buildList {
            add(ObjectAnimator.ofFloat(root, View.ALPHA, 1f, 0f))
            if (icon != null) {
                add(ObjectAnimator.ofFloat(icon, View.TRANSLATION_Y, 0f, -icon.height * SPLASH_ICON_TRAVEL))
                add(ObjectAnimator.ofFloat(icon, View.ALPHA, 1f, 0f))
            }
        }
        AnimatorSet().apply {
            playTogether(animators)
            duration = SPLASH_EXIT_MILLIS
            interpolator = DecelerateInterpolator()
            doOnEnd { provider.remove() }
            start()
        }
    }

    /**
     * `SplashScreenViewProvider.iconView` is non-null in its signature, but on API 31+ it
     * dereferences the platform icon view with `!!`, which throws when the splash has no icon.
     */
    private fun SplashScreenViewProvider.iconViewOrNull(): View? = try {
        iconView
    } catch (ignored: NullPointerException) {
        null
    }

    private companion object {
        /** motion.slow (APP_SPEC §10.6). */
        const val SPLASH_EXIT_MILLIS = 400L
        const val SPLASH_ICON_TRAVEL = 0.5f
    }
}
