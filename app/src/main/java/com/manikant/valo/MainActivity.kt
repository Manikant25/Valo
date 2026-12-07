package com.manikant.valo

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.os.Bundle
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.animation.doOnEnd
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.splashscreen.SplashScreenViewProvider
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.designsystem.util.isReduceMotionEnabled
import com.manikant.valo.navigation.ValoNavHost
import com.manikant.valo.startup.StartupViewModel
import org.koin.androidx.viewmodel.ext.android.viewModel

class MainActivity : ComponentActivity() {

    private val startupViewModel: StartupViewModel by viewModel()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)

        splashScreen.setKeepOnScreenCondition { !startupViewModel.isReady.value }
        splashScreen.setOnExitAnimationListener(::animateSplashExit)

        enableEdgeToEdge()
        setContent {
            ValoTheme {
                ValoNavHost()
            }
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
