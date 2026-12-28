package com.manikant.valo.core.data.assistant

import android.util.Log

/**
 * Where the cause of a chat question that failed at runtime goes, so a failure seen on a phone can
 * be told apart afterwards (the model's process stopped, the GPU was lost…). Only the error's
 * class is written, never its message or the user's words (APP_SPEC §11).
 */
fun interface ChatFailureLog {
    fun failure(error: Throwable, retried: Boolean)

    companion object {
        val NONE = ChatFailureLog { _, _ -> }

        /** Logcat on the phone; release builds strip it. */
        val LOGCAT = ChatFailureLog { error, retried ->
            Log.w(TAG, "Question failed: ${error.javaClass.simpleName}" + if (retried) " (asked again)" else "")
        }

        private const val TAG = "ValoChat"
    }
}
