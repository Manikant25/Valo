package com.manikant.valo.ai.modelstore

import androidx.work.NetworkType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URL

class NetworkPolicyTest {

    @Test
    fun wifiOnlyByDefault() {
        assertFalse(ModelSettings().allowMobileData)
        assertEquals(NetworkType.UNMETERED, NetworkPolicy.networkType(allowMobileData = false))
        assertTrue(NetworkPolicy.mayDownload(allowMobileData = false, Connection.Unmetered))
        assertFalse(NetworkPolicy.mayDownload(allowMobileData = false, Connection.Metered))
    }

    @Test
    fun mobileDataOnlyWhenTheUserAllowsIt() {
        assertEquals(NetworkType.CONNECTED, NetworkPolicy.networkType(allowMobileData = true))
        assertTrue(NetworkPolicy.mayDownload(allowMobileData = true, Connection.Metered))
        assertFalse(NetworkPolicy.mayDownload(allowMobileData = true, Connection.None))
    }
}

class ModelHostsTest {

    @Test
    fun onlyHuggingFaceAndItsCdnOverHttps() {
        assertTrue(ModelHosts.isAllowed(URL("https://huggingface.co/a/b/resolve/c/d")))
        assertTrue(ModelHosts.isAllowed(URL("https://us.aws.cdn.hf.co/xet-bridge-us/abc?Expires=1")))
        assertTrue(ModelHosts.isAllowed(URL("https://cdn-lfs.huggingface.co/x")))
        assertTrue(ModelHosts.isAllowed(URL("https://HuggingFace.co./x")))

        assertFalse(ModelHosts.isAllowed(URL("http://huggingface.co/x")))
        assertFalse(ModelHosts.isAllowed(URL("https://huggingface.co:8443/x")))
        assertFalse(ModelHosts.isAllowed(URL("https://user@huggingface.co/x")))
        assertFalse(ModelHosts.isAllowed(URL("https://huggingface.co.example.com/x")))
        assertFalse(ModelHosts.isAllowed(URL("https://evilhuggingface.co/x")))
        assertFalse(ModelHosts.isAllowed(URL("https://hf.co.example/x")))
        assertFalse(ModelHosts.isAllowed(URL("https://example.com/x")))
    }
}

class ModelStatesTest {

    private val defaults = ModelSettings()

    @Test
    fun aSmallPhoneIsLiteWhateverElseIsTrue() {
        val state = ModelStates.derive(DeviceTier.Unsupported, defaults, ready = true, 0, running(10))
        assertEquals(ModelState.Lite(LiteCause.DeviceTooSmall), state)
    }

    @Test
    fun theUsersLiteChoiceWins() {
        val state = ModelStates.derive(DeviceTier.Supported, ModelSettings(useLite = true), ready = true, 0, null)
        assertEquals(ModelState.Lite(LiteCause.UserChoice), state)
    }

    @Test
    fun aWarnTierPhoneMayStillDownload() {
        assertEquals(ModelState.NotDownloaded(), ModelStates.derive(DeviceTier.Warn, defaults, false, 0, null))
    }

    @Test
    fun aRunningJobReportsItsProgress() {
        val state = ModelStates.derive(DeviceTier.Supported, defaults, false, 0, running(500))
        assertEquals(ModelState.Downloading(500, 1000), state)
        assertEquals(0.5f, (state as ModelState.Downloading).fraction)
    }

    @Test
    fun aJobThatHasNotReportedYetShowsTheBytesAlreadyOnDisk() {
        val state = ModelStates.derive(DeviceTier.Supported, defaults, false, 300, running(0))
        assertEquals(ModelState.Downloading(300, 1000), state)
    }

    @Test
    fun aQueuedJobWaitsForWifiUnlessMobileDataIsAllowed() {
        val queued = WorkSnapshot(WorkSnapshot.Phase.Queued)
        assertEquals(
            ModelState.Waiting(wifiOnly = true, 200),
            ModelStates.derive(DeviceTier.Supported, defaults, false, 200, queued),
        )
        assertEquals(
            ModelState.Waiting(wifiOnly = false, 0),
            ModelStates.derive(DeviceTier.Supported, ModelSettings(allowMobileData = true), false, 0, queued),
        )
    }

    @Test
    fun verifyingThenReady() {
        val verifying = WorkSnapshot(WorkSnapshot.Phase.Verifying)
        assertEquals(ModelState.Verifying, ModelStates.derive(DeviceTier.Supported, defaults, false, 1000, verifying))
        val finished = WorkSnapshot(WorkSnapshot.Phase.Finished)
        assertEquals(ModelState.Ready, ModelStates.derive(DeviceTier.Supported, defaults, true, 0, finished))
    }

    @Test
    fun aCorruptDownloadShowsAsFailedUntilTheNextTry() {
        val failed = WorkSnapshot(WorkSnapshot.Phase.Failed, failure = FailureKind.Corrupt)
        assertEquals(
            ModelState.Failed(FailureKind.Corrupt),
            ModelStates.derive(DeviceTier.Supported, defaults, false, 0, failed),
        )
    }

    @Test
    fun aCancelledDownloadKeepsItsBytesForResuming() {
        assertEquals(
            ModelState.NotDownloaded(400),
            ModelStates.derive(DeviceTier.Supported, defaults, false, 400, null),
        )
    }

    @Test
    fun failuresMapToWhatTheUiShows() {
        assertEquals(FailureKind.Corrupt, ModelDownloadWorker.failureKind(DownloadFailure.Corrupt))
        assertEquals(FailureKind.NotEnoughSpace, ModelDownloadWorker.failureKind(DownloadFailure.NotEnoughSpace(5)))
        assertEquals(FailureKind.BlockedHost, ModelDownloadWorker.failureKind(DownloadFailure.BlockedHost("x")))
    }

    private fun running(downloaded: Long) = WorkSnapshot(WorkSnapshot.Phase.Downloading, downloaded, 1000)
}
