package com.manikant.valo.startup

import com.manikant.valo.core.data.home.HomeRepository

/**
 * Keeps the splash up until Home's money map is worked out (APP_SPEC §3), so the first Home frame
 * shows numbers rather than skeletons. Asking for [HomeRepository] reads the stored ledger, which
 * opens the database on its own if [UnlockDatabaseTask] hasn't yet: the two tasks never wait on
 * each other. Past the splash's 1.5 s cap, Home shows its skeletons and the snapshot arrives when
 * it is ready.
 */
class LoadHomeSnapshotTask(private val home: HomeRepository) : StartupTask {
    override suspend fun run() = home.awaitLoaded()
}
