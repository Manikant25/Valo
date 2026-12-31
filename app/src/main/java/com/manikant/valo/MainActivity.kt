package com.manikant.valo

import android.animation.Animator
import android.animation.AnimatorSet
import android.animation.Keyframe
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.animation.PathInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.animation.doOnEnd
import androidx.core.graphics.drawable.toDrawable
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.splashscreen.SplashScreenViewProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.manikant.valo.core.data.llm.ModelWorkScheduler
import com.manikant.valo.core.designsystem.character.LocalValoLandingSpot
import com.manikant.valo.core.designsystem.character.ValoLandingSpot
import com.manikant.valo.core.designsystem.component.LocalPrivacyMode
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.designsystem.util.isReduceMotionEnabled
import com.manikant.valo.core.ui.money.LocalNumberingStyle
import com.manikant.valo.core.ui.money.defaultNumberingStyle
import com.manikant.valo.feature.alerts.api.AlertLaunch
import com.manikant.valo.feature.assistant.api.ScamCheckRoute
import com.manikant.valo.feature.lock.impl.AppLockGate
import com.manikant.valo.navigation.ValoDeepLinks
import com.manikant.valo.shell.ValoApp
import com.manikant.valo.startup.StartupViewModel
import com.manikant.valo.startup.splashFlight
import com.manikant.valo.theme.DisplayPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel

class MainActivity : ComponentActivity() {

    private val startupViewModel: StartupViewModel by viewModel()
    private val displayPreferences: DisplayPreferences by inject()
    private val modelWork: ModelWorkScheduler by inject()

    /** Where the splash's coin lands: Valo in Home's header, or on the lock screen. */
    private val landingSpot = ValoLandingSpot()

    /** A message shared to Valo (W-03) that scam check hasn't opened yet. */
    private val sharedText = MutableStateFlow<String?>(null)

    /** The screen a `valo://` address asked for (the widget, W-01; app shortcuts, W-02), not opened yet. */
    private val deepLink = MutableStateFlow<Any?>(null)

    /** The alert a tapped notification is for, until the shell has opened it. */
    private val openedAlert = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        // Only a fresh start: after a configuration change the screen it opened is already there.
        if (savedInstanceState == null) {
            sharedText.value = intent.sharedText()
            deepLink.value = intent.deepLinkRoute()
            openedAlert.value = intent.getStringExtra(AlertLaunch.EXTRA_ALERT_ID)
        }

        // Each time Valo is opened, background reading the user paused from its notification carries on (#292).
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { withContext(Dispatchers.IO) { modelWork.resume() } }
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
                    LocalValoLandingSpot provides landingSpot,
                ) {
                    // L-01: with app lock on, the lock screen covers everything until the user unlocks.
                    AppLockGate {
                        val shared by sharedText.collectAsState()
                        val alert by openedAlert.collectAsState()
                        val link by deepLink.collectAsState()
                        ValoApp(
                            sharedText = shared,
                            onSharedTextOpened = { sharedText.value = null },
                            openAlert = alert,
                            onAlertOpened = { openedAlert.value = null },
                            deepLink = link,
                            onDeepLinkOpened = { deepLink.value = null },
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.sharedText()?.let { sharedText.value = it }
        intent.deepLinkRoute()?.let { deepLink.value = it }
        intent.getStringExtra(AlertLaunch.EXTRA_ALERT_ID)?.let { openedAlert.value = it }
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
     * The splash hands over to the first screen (APP_SPEC §3): the coin flies into Valo on that
     * screen (the Home header at companion size, or the lock screen's Valo) and fades into it, while
     * the splash background fades so Home fades in underneath (motion.slow, 400 ms, emphasized
     * decelerate). Without a landing spot, the coin slides up and fades instead. With system
     * animations off, the splash is removed at once.
     *
     * The system can show the splash without an icon, or with a zero-size icon view (launch from a
     * notification, a deep link or `am start`, and solid-colour splashes on Android 13+). Then only
     * the background fades (#167).
     */
    private fun animateSplashExit(provider: SplashScreenViewProvider) {
        if (isReduceMotionEnabled()) {
            provider.remove()
            return
        }
        val root: View = provider.view
        val icon: View? = provider.iconViewOrNull()
        val target = landingSpot.coin
        val animators = buildList {
            addAll(backgroundFade(root))
            if (icon != null) addAll(iconExit(icon, target))
        }
        AnimatorSet().apply {
            playTogether(animators)
            duration = SPLASH_EXIT_MILLIS
            interpolator = EMPHASIZED_DECELERATE
            doOnEnd { provider.remove() }
            start()
        }
    }

    /** The splash background fades out; the icon fades on its own, so the flight stays visible. */
    private fun backgroundFade(root: View): List<Animator> {
        val background = root.background?.mutate()
        return if (background != null) {
            listOf(
                ValueAnimator.ofInt(OPAQUE, 0).apply {
                    addUpdateListener { background.alpha = it.animatedValue as Int }
                },
            )
        } else {
            listOf(fadeOut(root))
        }
    }

    /**
     * The coin flies onto [target]. Without a landing spot, or with no flight to make (a zero-size
     * icon view, #167), the coin slides away instead; for a zero-size view that draws nothing.
     */
    private fun iconExit(icon: View, target: Rect?): List<Animator> {
        val at = IntArray(2).also(icon::getLocationInWindow)
        val flight = target?.let {
            splashFlight(at[0].toFloat(), at[1].toFloat(), icon.width.toFloat(), icon.height.toFloat(), it)
        } ?: return slideAway(icon)
        return listOf(
            ObjectAnimator.ofFloat(icon, View.TRANSLATION_X, 0f, flight.dx),
            ObjectAnimator.ofFloat(icon, View.TRANSLATION_Y, 0f, flight.dy),
            ObjectAnimator.ofFloat(icon, View.SCALE_X, 1f, flight.scale),
            ObjectAnimator.ofFloat(icon, View.SCALE_Y, 1f, flight.scale),
            fadeOut(icon),
        )
    }

    private fun slideAway(icon: View): List<Animator> = listOf(
        ObjectAnimator.ofFloat(icon, View.TRANSLATION_Y, 0f, -icon.height * SPLASH_ICON_TRAVEL),
        ObjectAnimator.ofFloat(icon, View.ALPHA, 1f, 0f),
    )

    /** Fully visible for most of the exit, then fades into what is underneath. */
    private fun fadeOut(view: View): Animator = ObjectAnimator.ofPropertyValuesHolder(
        view,
        PropertyValuesHolder.ofKeyframe(
            View.ALPHA,
            Keyframe.ofFloat(0f, 1f),
            Keyframe.ofFloat(SPLASH_FADE_FROM, 1f),
            Keyframe.ofFloat(1f, 0f),
        ),
    )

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

        /** Where in the exit the flying coin starts to fade into the landed Valo. */
        const val SPLASH_FADE_FROM = 0.6f
        const val OPAQUE = 255

        /** Material's emphasized decelerate curve: fast off the mark, a long soft landing. */
        @Suppress("MagicNumber") // The curve's control points.
        val EMPHASIZED_DECELERATE = PathInterpolator(0.05f, 0.7f, 0.1f, 1f)
    }
}
