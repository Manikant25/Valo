plugins {
    alias(libs.plugins.valo.android.test)
    alias(libs.plugins.baselineprofile)
}

android {
    namespace = "com.manikant.valo.benchmarks"
    targetProjectPath = ":app"
}

// Generate profiles on whatever device is connected (an API 33+ emulator or a real phone).
baselineProfile {
    useConnectedDevices = true
}

// Pass the tested app's application ID (com.manikant.valo or com.manikant.valo.full) to the tests.
androidComponents {
    onVariants { variant ->
        val loader = variant.artifacts.getBuiltArtifactsLoader()
        variant.instrumentationRunnerArguments.put(
            "targetAppId",
            variant.testedApks.map { loader.load(it)?.applicationId ?: error("No tested APK") },
        )
    }
}

dependencies {
    implementation(libs.androidx.junit)
    implementation(libs.androidx.test.uiautomator)
    implementation(libs.androidx.benchmark.macro.junit4)
}
