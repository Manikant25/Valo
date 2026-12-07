package com.manikant.valo

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.os.Bundle
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.animation.doOnEnd
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.splashscreen.SplashScreenViewProvider
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.designsystem.util.isReduceMotionEnabled
import com.manikant.valo.navigation.ValoNavHost
import com.manikant.valo.startup.StartupViewModel

class MainActivity : ComponentActivity() {

    private val startupViewModel: StartupViewModel by viewModels()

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
     */
    private fun animateSplashExit(provider: SplashScreenViewProvider) {
        if (isReduceMotionEnabled()) {
            provider.remove()
            return
        }
        val icon: View = provider.iconView
        val root: View = provider.view
        AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(icon, View.TRANSLATION_Y, 0f, -icon.height * SPLASH_ICON_TRAVEL),
                ObjectAnimator.ofFloat(icon, View.ALPHA, 1f, 0f),
                ObjectAnimator.ofFloat(root, View.ALPHA, 1f, 0f),
            )
            duration = SPLASH_EXIT_MILLIS
            interpolator = DecelerateInterpolator()
            doOnEnd { provider.remove() }
            start()
        }
    }

    private companion object {
        /** motion.slow (APP_SPEC §10.6). */
        const val SPLASH_EXIT_MILLIS = 400L
        const val SPLASH_ICON_TRAVEL = 0.5f
    }
}
