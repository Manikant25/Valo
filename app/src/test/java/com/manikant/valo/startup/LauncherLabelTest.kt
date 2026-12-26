package com.manikant.valo.startup

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * #243 QA-61: the debug, full and benchmark builds, installed next to each other, each have their
 * own name in the launcher, recents and the widget picker. Release builds are "Valo".
 */
@Config(application = Application::class)
@RunWith(AndroidJUnit4::class)
class LauncherLabelTest {

    @Test
    fun eachBuildHasItsOwnLauncherName() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val label = context.applicationInfo.loadLabel(context.packageManager).toString()

        val expected = when {
            BuildConfig.BUILD_TYPE == "debug" && BuildConfig.FLAVOR == "full" -> "Valo full debug"
            BuildConfig.BUILD_TYPE == "debug" -> "Valo debug"
            else -> "Valo"
        }
        assertEquals(expected, label)
    }
}
