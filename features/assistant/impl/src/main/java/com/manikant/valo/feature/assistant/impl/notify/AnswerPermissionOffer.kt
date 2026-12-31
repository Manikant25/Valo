package com.manikant.valo.feature.assistant.impl.notify

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.manikant.valo.feature.assistant.impl.R

/**
 * Back in the chat after leaving a question running ([leftRunning], #292): if Valo may not post
 * notifications (Android 13+) and never offered before, a short dialog offers, once, to say when
 * an answer is ready, then asks for `POST_NOTIFICATIONS`. Refused, nothing breaks: the answer
 * simply waits in the chat. [onSeen] is called either way.
 */
@Composable
internal fun AnswerPermissionOffer(leftRunning: Boolean, onSeen: () -> Unit) {
    val context = LocalContext.current
    var offering by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    // Only once the chat is on screen again, never while Valo is still in the background.
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val onScreen = lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    LaunchedEffect(leftRunning, onScreen) {
        if (!leftRunning || !onScreen) return@LaunchedEffect
        if (shouldOffer(context)) {
            markOffered(context)
            offering = true
        }
        onSeen()
    }
    if (!offering) return
    AlertDialog(
        onDismissRequest = { offering = false },
        title = { Text(stringResource(R.string.answer_offer_title)) },
        text = { Text(stringResource(R.string.answer_offer_body)) },
        confirmButton = {
            TextButton(
                onClick = {
                    offering = false
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                },
            ) { Text(stringResource(R.string.answer_offer_allow)) }
        },
        dismissButton = {
            TextButton(onClick = { offering = false }) { Text(stringResource(R.string.answer_offer_not_now)) }
        },
    )
}

private const val PREFERENCES = "valo.chat"
private const val KEY_OFFERED = "answer_notifications_offered"

/** Android 13+, not allowed yet, and never offered. */
internal fun shouldOffer(context: Context): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
    PackageManager.PERMISSION_GRANTED &&
    !context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(KEY_OFFERED, false)

private fun markOffered(context: Context) {
    context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putBoolean(KEY_OFFERED, true).apply()
}
