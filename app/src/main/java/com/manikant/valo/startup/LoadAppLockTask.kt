package com.manikant.valo.startup

import com.manikant.valo.feature.lock.api.AppLock

/**
 * Keeps the splash up until the app lock setting is read (APP_SPEC §3), so with app lock on the
 * splash hands over to the lock screen (L-01), never to a frame of Home.
 */
class LoadAppLockTask(private val appLock: AppLock) : StartupTask {
    override suspend fun run() = appLock.awaitFirstRead()
}
