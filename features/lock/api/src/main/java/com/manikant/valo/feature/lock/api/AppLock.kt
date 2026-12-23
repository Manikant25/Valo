package com.manikant.valo.feature.lock.api

import kotlinx.coroutines.flow.StateFlow

/**
 * App lock (L-01, APP_SPEC §3): whether Valo is locked right now. When it is, `:app` draws the
 * unlock screen over everything, so no screen, deep link or shared message shows an amount
 * before the user unlocks with their fingerprint, face or screen lock.
 */
interface AppLock {

    /** The lock's state: [AppLockState.Checking] until the stored setting has been read. */
    val state: StateFlow<AppLockState>

    /** Suspends until the stored setting has been read once, so the splash can wait for it. */
    suspend fun awaitFirstRead()
}

/** Where app lock stands. */
enum class AppLockState {
    /** The stored setting isn't read yet: nothing with an amount may show. */
    Checking,

    /** App lock is on and the user hasn't unlocked since Valo started or last timed out. */
    Locked,

    /** App lock is off, or the user has unlocked. */
    Unlocked,
}
