package com.manikant.valo.feature.lock.impl

import org.junit.Assert.assertEquals
import org.junit.Test

/** Balances never show in recent apps while screenshots are blocked or app lock is on. */
class ScreenPrivacyTest {

    @Test
    fun blockScreenshotsBlanksEverythingOnEveryVersion() {
        for (sdk in SDKS) {
            for (lock in listOf(false, true)) {
                assertEquals(ScreenPrivacy(secureWindow = true, recentsPreview = false), screenPrivacy(true, lock, sdk))
            }
        }
    }

    @Test
    fun appLockAloneHidesThePreviewButKeepsScreenshotsOnAndroid13AndNewer() {
        for (sdk in listOf(TIRAMISU, 34, 35, 36, 37)) {
            assertEquals(ScreenPrivacy(secureWindow = false, recentsPreview = false), screenPrivacy(false, true, sdk))
        }
    }

    @Test
    fun appLockAloneFallsBackToASecureWindowOnAndroid12AndOlder() {
        for (sdk in listOf(29, 30, 31, 32)) {
            assertEquals(ScreenPrivacy(secureWindow = true, recentsPreview = false), screenPrivacy(false, true, sdk))
        }
    }

    @Test
    fun withBothOffTheUserCanScreenshotAndRecentsShowsValo() {
        for (sdk in SDKS) {
            assertEquals(ScreenPrivacy(secureWindow = false, recentsPreview = true), screenPrivacy(false, false, sdk))
        }
    }

    private companion object {
        const val TIRAMISU = 33
        val SDKS = 29..37
    }
}
