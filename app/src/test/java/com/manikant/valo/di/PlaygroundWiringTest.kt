package com.manikant.valo.di

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.debug.DeveloperScreens
import com.manikant.valo.debug.LiteRtPlaygroundRuntime
import com.manikant.valo.feature.debug.impl.playground.PlaygroundRuntime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.koinApplication
import org.robolectric.annotation.Config

/**
 * The LLM playground's runtime is bound only with the developer screens (debug builds), to
 * LiteRT-LM, with the model in the app's external files dir where `adb push` can put it.
 */
@Config(application = Application::class)
@RunWith(AndroidJUnit4::class)
class PlaygroundWiringTest {

    private val context = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun debugBuildsBindThePlaygroundToLiteRtLm() {
        val koin = koinApplication {
            androidContext(context)
            modules(valoModules)
        }.koin

        val runtime = koin.get<PlaygroundRuntime>()

        assertTrue(runtime is LiteRtPlaygroundRuntime)
        val expected = context.getExternalFilesDir(null)!!.resolve("models/gemma-4-E2B-it.litertlm")
        assertEquals(expected, runtime.modelFile)
        assertEquals(2_588_147_712, runtime.integrity.sizeBytes)
        koin.close()
    }

    @Test
    fun theGraphWithoutTheDeveloperScreensHasNoPlayground() {
        val koin = koinApplication {
            androidContext(context)
            modules(valoModules - DeveloperScreens.modules.toSet())
        }.koin

        assertNull(koin.getOrNull<PlaygroundRuntime>())
        koin.close()
    }
}
