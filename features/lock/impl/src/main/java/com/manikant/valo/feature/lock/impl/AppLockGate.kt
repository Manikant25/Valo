package com.manikant.valo.feature.lock.impl

import android.app.Activity
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.manikant.valo.core.designsystem.character.LocalValoLandingSpot
import com.manikant.valo.feature.lock.api.AppLockState
import kotlinx.coroutines.flow.first
import org.koin.compose.viewmodel.koinViewModel

/**
 * App lock around the whole app (L-01, T-04). While Valo is locked (or the setting isn't read
 * yet), [content] stays composed, so the screen the user was on and its back stack survive, but
 * it is invisible, hidden from screen readers and covered by the lock screen, which takes every
 * touch. The prompt opens by itself each time Valo locks, once the screen is in front.
 *
 * It also applies the screen privacy settings to the window (see [screenPrivacy]): `FLAG_SECURE`
 * (blank screenshots, recordings and recent-apps preview) while "Block screenshots" is on, which is
 * the default and applies before the setting is read; and no recent-apps preview while app lock is
 * on.
 */
@Composable
fun AppLockGate(content: @Composable () -> Unit) {
    val viewModel: LockViewModel = koinViewModel()
    // Not collectAsStateWithLifecycle: a lock that happens in the background must already be
    // in the state when the app comes back, not one frame later.
    val state by viewModel.state.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val message by viewModel.message.collectAsState()
    val opening by viewModel.opening.collectAsState()

    AppForegroundEffect(onForeground = viewModel::onForeground, onBackground = viewModel::onBackground)
    SecureWindowEffect(
        blockScreenshots = settings?.blockScreenshots ?: true,
        hideInRecents = settings?.enabled == true,
    )

    val open = state == AppLockState.Unlocked
    Box(Modifier.fillMaxSize()) {
        Box(if (open) Modifier.fillMaxSize() else Modifier.fillMaxSize().alpha(0f).clearAndSetSemantics {}) {
            // While locked, the splash's coin lands on the lock screen's Valo, not Home's.
            val landing = if (open) LocalValoLandingSpot.current else null
            CompositionLocalProvider(LocalValoLandingSpot provides landing, content = content)
        }
        // After an unlock the lock screen stays over the app a moment longer while it opens.
        if (!open || opening) LockGate(state, message, opening = open && opening, viewModel = viewModel)
    }
}

@Composable
private fun LockGate(state: AppLockState, message: String?, opening: Boolean, viewModel: LockViewModel) {
    val context = LocalContext.current
    val prompt = rememberLockPrompt(viewModel::onOutcome)
    val title = stringResource(R.string.lock_title)
    val hasScreenLock = context.hasScreenLock()
    val action = when {
        state == AppLockState.Checking -> LockAction.None
        hasScreenLock -> LockAction.Unlock
        else -> LockAction.OpenWithoutScreenLock
    }
    // Once per lock: as soon as Valo is in front, ask, so the usual unlock is a single touch. Only
    // once: coming back from the system's screen-lock UI must not ask again. Keyed on the state
    // too, so a lock that comes while the screen is still opening asks again.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(action, state) {
        if (action != LockAction.Unlock) return@LaunchedEffect
        lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
        if (viewModel.state.value == AppLockState.Locked) prompt.show(title)
    }
    LockScreen(
        action = action,
        message = message,
        onUnlock = { prompt.show(title) },
        onOpenWithoutScreenLock = viewModel::openWithoutScreenLock,
        opening = opening,
        onOpened = viewModel::onOpened,
    )
}

/** Reports the whole app going to the background and coming back (not single activities). */
@Composable
private fun AppForegroundEffect(onForeground: () -> Unit, onBackground: () -> Unit) {
    val foreground by rememberUpdatedState(onForeground)
    val background by rememberUpdatedState(onBackground)
    DisposableEffect(Unit) {
        val lifecycle = ProcessLifecycleOwner.get().lifecycle
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> foreground()
                Lifecycle.Event.ON_STOP -> background()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
}

@Composable
private fun SecureWindowEffect(blockScreenshots: Boolean, hideInRecents: Boolean) {
    val activity = LocalActivity.current ?: return
    DisposableEffect(activity, blockScreenshots, hideInRecents) {
        activity.applyScreenPrivacy(blockScreenshots, hideInRecents)
        onDispose {}
    }
}

internal fun Activity.applyScreenPrivacy(blockScreenshots: Boolean, hideInRecents: Boolean) {
    val privacy = screenPrivacy(blockScreenshots, hideInRecents, Build.VERSION.SDK_INT)
    if (privacy.secureWindow) {
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    } else {
        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        setRecentsScreenshotEnabled(privacy.recentsPreview)
    }
}

/**
 * What the window allows. [secureWindow]: `FLAG_SECURE`, which blanks screenshots, recordings and
 * the recent-apps preview. [recentsPreview]: whether recent apps may show what Valo shows, applied
 * with `setRecentsScreenshotEnabled` on Android 13+.
 */
internal data class ScreenPrivacy(val secureWindow: Boolean, val recentsPreview: Boolean)

/**
 * "Block screenshots" blanks everything. With only app lock on, recent apps must still not show
 * balances behind the lock: Android 13+ hides the preview alone, so screenshots stay allowed, but
 * Android 10 to 12 can only hide it with `FLAG_SECURE`, so there screenshots come out blank too.
 */
internal fun screenPrivacy(blockScreenshots: Boolean, hideInRecents: Boolean, sdkInt: Int): ScreenPrivacy {
    val canHidePreviewAlone = sdkInt >= Build.VERSION_CODES.TIRAMISU
    return ScreenPrivacy(
        secureWindow = blockScreenshots || (hideInRecents && !canHidePreviewAlone),
        recentsPreview = !blockScreenshots && !hideInRecents,
    )
}
