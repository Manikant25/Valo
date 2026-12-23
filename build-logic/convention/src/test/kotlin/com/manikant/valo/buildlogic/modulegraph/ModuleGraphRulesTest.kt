package com.manikant.valo.buildlogic.modulegraph

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModuleGraphRulesTest {

    @Test
    fun appMayDependOnFeatureImpls() {
        assertOk(module(":app", projects = listOf(dep(":features:home:impl"))))
    }

    @Test
    fun featureImplMayDependOnOtherFeatureApi() {
        assertOk(module(":features:home:impl", projects = listOf(dep(":features:plan:api"))))
    }

    @Test
    fun featureImplMustNotDependOnAnotherImpl() {
        val violations = check(module(":features:home:impl", projects = listOf(dep(":features:plan:impl"))))
        assertEquals(1, violations.size)
        assertTrue(violations.single().contains(":features:plan:api instead"))
    }

    @Test
    fun featureApiMustNotDependOnAnImpl() {
        assertBroken(module(":features:home:api", projects = listOf(dep(":features:home:impl"))))
    }

    @Test
    fun implDependencyIsCaughtInTestConfigurationsToo() {
        val dep = DeclaredDependency("testImplementation", ":features:plan:impl")
        assertBroken(module(":features:home:impl", projects = listOf(dep)))
    }

    @Test
    fun featuresMustNotUseDatabaseOrCaptureDirectly() {
        assertBroken(module(":features:home:impl", projects = listOf(dep(":core:database"))))
        assertBroken(module(":features:home:api", projects = listOf(dep(":capture:notifications"))))
        assertOk(module(":features:home:impl", projects = listOf(dep(":core:data"))))
        assertOk(module(":core:data", projects = listOf(dep(":core:database"), dep(":capture:statements"))))
    }

    @Test
    fun featuresUseTheLlmInterfacesNotTheRuntime() {
        assertOk(module(":features:debug:impl", projects = listOf(dep(":ai:llm"))))
        assertBroken(module(":features:debug:impl", projects = listOf(dep(":ai:llm-litertlm"))))
        val debugOnly = DeclaredDependency("debugImplementation", ":ai:llm-litertlm")
        assertBroken(module(":features:assistant:impl", projects = listOf(debugOnly)))
        val library = dep("com.google.ai.edge.litertlm:litertlm-android")
        assertBroken(module(":features:assistant:impl", externals = listOf(library)))
        assertOk(module(":app", projects = listOf(debugOnly)))
    }

    @Test
    fun packsUseOnlyThePackContractAndPureCore() {
        val contract = listOf(dep(":domain:regions"), dep(":core:model"), dep(":core:common"))
        assertOk(module(":packs:india", projects = contract))
        assertBroken(module(":packs:india", projects = listOf(dep(":domain:ingest"))))
        assertBroken(module(":packs:india", projects = listOf(dep(":core:data"))))
        assertBroken(module(":packs:india", externals = listOf(dep("androidx.core:core-ktx"))))
        assertBroken(module(":packs:india", plugins = setOf("com.android.library")))
        val testOnly = DeclaredDependency("testImplementation", ":domain:ingest")
        assertOk(module(":packs:india", projects = contract + testOnly))
    }

    @Test
    fun coreAndDomainNeverDependOnAPackOutsideTests() {
        assertBroken(module(":domain:ingest", projects = listOf(dep(":packs:india"))))
        assertBroken(module(":core:data", projects = listOf(dep(":packs:india"))))
        assertOk(module(":domain:ingest", projects = listOf(DeclaredDependency("testImplementation", ":packs:india"))))
        val fixtures = DeclaredDependency("testFixturesImplementation", ":packs:india")
        assertOk(module(":domain:ledger", projects = listOf(fixtures)))
        assertOk(module(":core:data", projects = listOf(DeclaredDependency("testImplementation", ":packs:india"))))
        assertOk(module(":app", projects = listOf(dep(":packs:india"))))
    }

    @Test
    fun domainMayUseOtherDomainAndPureCoreModules() {
        val deps = listOf(dep(":domain:ledger"), dep(":core:common"), dep(":core:model"))
        val coroutines = dep("org.jetbrains.kotlinx:kotlinx-coroutines-core")
        assertOk(module(":domain:engines", projects = deps, externals = listOf(coroutines)))
    }

    @Test
    fun domainMustNotApplyAndroidOrComposePlugins() {
        assertBroken(module(":domain:engines", plugins = setOf("com.android.library")))
        assertBroken(module(":domain:engines", plugins = setOf("com.android.kotlin.multiplatform.library")))
        assertBroken(module(":domain:engines", plugins = setOf("org.jetbrains.kotlin.plugin.compose")))
    }

    @Test
    fun domainMustNotUseAndroidComposeRoomOrLlmLibraries() {
        for (library in listOf(
            "androidx.compose.runtime:runtime",
            "androidx.room:room-runtime",
            "com.google.android.material:material",
            "org.jetbrains.compose.runtime:runtime",
            "com.google.mediapipe:tasks-genai",
        )) {
            assertBroken(module(":domain:engines", externals = listOf(dep(library))))
        }
    }

    @Test
    fun domainMustNotDependOnAndroidModules() {
        assertBroken(module(":domain:engines", projects = listOf(dep(":core:designsystem"))))
        assertBroken(module(":domain:engines", projects = listOf(dep(":core:database"))))
    }

    @Test
    fun designSystemMustNotDependOnOtherValoModules() {
        assertBroken(module(":core:designsystem", projects = listOf(dep(":core:model"))))
        assertOk(module(":core:designsystem", externals = listOf(dep("androidx.compose.ui:ui"))))
        val screenshots = ":core:screenshot-testing"
        assertOk(module(":core:designsystem", projects = listOf(DeclaredDependency("testImplementation", screenshots))))
        assertBroken(module(":core:designsystem", projects = listOf(dep(screenshots))))
    }

    @Test
    fun smsCaptureOnlyInFullFlavor() {
        assertOk(module(":app", projects = listOf(DeclaredDependency("fullImplementation", ":capture:sms"))))
        assertBroken(module(":app", projects = listOf(dep(":capture:sms"))))
        assertBroken(module(":app", projects = listOf(DeclaredDependency("playImplementation", ":capture:sms"))))
    }

    @Test
    fun toolingConfigurationsAreIgnored() {
        val lint = DeclaredDependency("lintChecks", ":lint-rules")
        assertOk(module(":core:designsystem", projects = listOf(lint)))
        assertOk(module(":app", projects = listOf(DeclaredDependency("baselineProfile", ":benchmarks"))))
        val lintRunner = DeclaredDependency("androidLintTool", "com.android.tools.lint:lint-gradle")
        assertOk(module(":domain:ledger", externals = listOf(lintRunner)))
    }

    @Test
    fun selfDependencyOnTestClasspathIsIgnored() {
        val self = DeclaredDependency("debugUnitTestCompileClasspath", ":features:home:impl")
        assertOk(module(":features:home:impl", projects = listOf(self)))
    }

    @Test
    fun currentModulesPass() {
        val homeDeps = listOf(dep(":core:designsystem"), dep(":features:home:api"))
        assertOk(module(":features:home:impl", projects = homeDeps))
        assertOk(module(":app", projects = listOf(dep(":features:home:impl"), dep(":core:designsystem"))))
    }

    private fun dep(target: String) = DeclaredDependency("implementation", target)

    private fun module(
        path: String,
        plugins: Set<String> = emptySet(),
        projects: List<DeclaredDependency> = emptyList(),
        externals: List<DeclaredDependency> = emptyList(),
    ) = ModuleSnapshot(path, plugins, projects, externals)

    private fun check(module: ModuleSnapshot) = ModuleGraphRules.check(module)

    private fun assertOk(module: ModuleSnapshot) {
        val violations = check(module)
        assertTrue("Expected no violations for ${module.path}, got:\n$violations", violations.isEmpty())
    }

    private fun assertBroken(module: ModuleSnapshot) {
        assertTrue("Expected a violation for $module", check(module).isNotEmpty())
    }
}
