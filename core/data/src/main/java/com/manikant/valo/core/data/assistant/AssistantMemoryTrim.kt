package com.manikant.valo.core.data.assistant

import android.content.ComponentCallbacks2
import android.content.res.Configuration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Passes the system's memory warnings to [runtime] ([AssistantRuntime.trimMemory]): once the app's
 * UI is hidden, or on any stronger level, what the assistant holds idle is freed. The chat screen
 * frees the model when the app goes to the background too, but only while it is open; this covers
 * a model left loaded after the chat was closed (#287).
 */
internal class AssistantMemoryTrim(
    private val runtime: AssistantRuntime,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : ComponentCallbacks2 {

    override fun onTrimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) scope.launch { runtime.trimMemory() }
    }

    override fun onConfigurationChanged(newConfig: Configuration) = Unit

    @Deprecated("Deprecated in Java")
    override fun onLowMemory() {
        scope.launch { runtime.trimMemory() }
    }
}
