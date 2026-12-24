package com.manikant.valo.core.ui.share

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SharedImagesTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun deletesOnlyImagesOldEnoughForTheReceivingAppToHaveReadThem() {
        val folder = temp.newFolder(SharedImages.FOLDER)
        val now = 10L * SharedImages.MAX_AGE_MILLIS
        val old = folder.resolve("valo-chart-1.png").apply { writeText("x") }
        old.setLastModified(now - SharedImages.MAX_AGE_MILLIS)
        val recent = folder.resolve("valo-chart-2.png").apply { writeText("x") }
        recent.setLastModified(now - SharedImages.MAX_AGE_MILLIS + 1_000)

        assertEquals(1, SharedImages.deleteOld(folder, now))

        assertEquals(listOf("valo-chart-2.png"), folder.list().orEmpty().toList())
    }

    @Test
    fun anEmptyOrMissingFolderIsFine() {
        assertEquals(0, SharedImages.deleteOld(temp.root.resolve("missing"), now = 0L))
    }
}
