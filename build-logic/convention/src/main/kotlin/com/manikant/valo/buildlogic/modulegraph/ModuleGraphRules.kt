package com.manikant.valo.buildlogic.modulegraph

/** One dependency a module declares: the configuration it is declared in and what it points at. */
data class DeclaredDependency(
    /** e.g. `implementation`, `fullImplementation`, `testImplementation`. */
    val configuration: String,
    /** A project path (`:core:database`) or an external module (`androidx.room:room-runtime`). */
    val target: String,
)

/** What the rules need to know about one module. */
data class ModuleSnapshot(
    val path: String,
    /** Ids of the plugins in [ModuleGraphRules.WATCHED_PLUGINS] that the module applies. */
    val plugins: Set<String>,
    val projectDependencies: List<DeclaredDependency>,
    val externalDependencies: List<DeclaredDependency>,
)

/**
 * The module dependency rules from PROJECT.md §13 ("Dependency rules"). Pure logic, so it can be
 * unit-tested without Gradle; [CheckModuleGraphTask] feeds it each module's declared dependencies.
 *
 * Each rule looks at one module and the modules it names directly, so a module that doesn't
 * exist yet is covered as soon as it is added.
 */
object ModuleGraphRules {

    /** Plugins the rules care about; the task reports which of these a module applies. */
    val WATCHED_PLUGINS = setOf(
        "com.android.application",
        "com.android.library",
        "com.android.test",
        "com.android.dynamic-feature",
        "com.android.kotlin.multiplatform.library",
        "org.jetbrains.kotlin.android",
        "org.jetbrains.kotlin.plugin.compose",
        "org.jetbrains.compose",
        "androidx.room",
    )

    /**
     * Configurations that hold build tooling rather than code the module compiles against:
     * lint checks, the lint runner itself (`androidLintTool`, added to plain JVM modules by the
     * standalone lint plugin), the Baseline Profile producer, detekt plugins. The rules ignore them.
     */
    val TOOLING_CONFIGURATIONS = setOf(
        "lintChecks",
        "lintPublish",
        "androidLintTool",
        "baselineProfile",
        "detektPlugins",
    )

    /** Modules a `domain:*` module may use: other domain modules and the pure-Kotlin core modules. */
    private val PURE_KOTLIN_MODULES = listOf(":domain:", ":core:common", ":core:model", ":core:testing")

    /** Modules a region pack may use (PROJECT §13): the pack contract and the pure-Kotlin core types. */
    private val PACK_MODULES = setOf(":domain:regions", ":core:model", ":core:common")

    /** Library groups that mean Android, Compose, Room or an on-device LLM runtime. */
    private val NON_PURE_GROUPS = listOf(
        "androidx.",
        "com.android.",
        "com.google.android.",
        "org.jetbrains.compose",
        "com.google.mediapipe",
        "com.google.ai.edge",
    )

    private val FEATURE_IMPL = Regex("""^:features:[^:]+:impl$""")

    private const val SCREENSHOT_TESTING = ":core:screenshot-testing"

    private const val LLM_RUNTIME_MODULE = ":ai:llm-litertlm"
    private const val LLM_RUNTIME_GROUP = "com.google.ai.edge.litertlm"

    /** Returns one message per broken rule; empty when the module is fine. */
    fun check(module: ModuleSnapshot): List<String> {
        // AGP adds a module to its own test classpaths; that edge isn't a dependency between modules.
        val projects = module.projectDependencies.filter {
            it.configuration !in TOOLING_CONFIGURATIONS && it.target != module.path
        }
        val externals = module.externalDependencies.filter { it.configuration !in TOOLING_CONFIGURATIONS }
        return buildList {
            addAll(featureImplOnlyFromApp(module.path, projects))
            addAll(featuresUseInterfaces(module.path, projects))
            addAll(featuresUseLlmInterfaces(module.path, projects, externals))
            addAll(domainIsPureKotlin(module, projects, externals))
            addAll(packsArePureKotlin(module, projects, externals))
            addAll(coreAndDomainNeverUsePacks(module.path, projects))
            addAll(designSystemHasNoMoneyTypes(module.path, projects))
            addAll(smsOnlyInFullFlavor(module.path, projects))
        }
    }

    /** A feature's `:impl` is wired only by the app; everything else uses its `:api`. */
    private fun featureImplOnlyFromApp(path: String, deps: List<DeclaredDependency>): List<String> {
        if (isApp(path)) return emptyList()
        return deps.filter { FEATURE_IMPL.matches(it.target) }.map {
            "$path depends on ${it.target} (${it.configuration}). Only :app may depend on a feature's " +
                ":impl module; depend on ${it.target.removeSuffix(":impl")}:api instead."
        }
    }

    /** Features reach data and capture through `:core:data` interfaces, never directly. */
    private fun featuresUseInterfaces(path: String, deps: List<DeclaredDependency>): List<String> {
        if (!path.startsWith(":features:")) return emptyList()
        return deps.filter { it.target == ":core:database" || it.target.startsWith(":capture:") }.map {
            "$path depends on ${it.target} (${it.configuration}). Features must not use :core:database " +
                "or capture:* directly; go through :core:data."
        }
    }

    /**
     * Features see the model through `:ai:llm`'s interfaces. The runtime (`:ai:llm-litertlm` and the
     * LiteRT-LM library) is bound by `:app` in Koin, so changing runtimes never touches a feature.
     */
    private fun featuresUseLlmInterfaces(
        path: String,
        projects: List<DeclaredDependency>,
        externals: List<DeclaredDependency>,
    ): List<String> {
        if (!path.startsWith(":features:")) return emptyList()
        val runtimes = projects.filter { it.target == LLM_RUNTIME_MODULE } +
            externals.filter { it.target.startsWith(LLM_RUNTIME_GROUP) }
        return runtimes.map {
            "$path depends on ${it.target} (${it.configuration}). Features use the model through " +
                ":ai:llm's interfaces; :app binds the runtime in Koin."
        }
    }

    /** `domain:*` must run on a plain JVM (tools-cli, evals): no Android, Compose, Room or LLM runtime. */
    private fun domainIsPureKotlin(
        module: ModuleSnapshot,
        projects: List<DeclaredDependency>,
        externals: List<DeclaredDependency>,
    ): List<String> {
        val path = module.path
        if (!path.startsWith(":domain:")) return emptyList()
        val plugins = module.plugins.sorted().map {
            "$path applies plugin $it. domain:* modules are pure Kotlin: no Android, Compose or Room."
        }
        val libraries = externals.filter { dep -> NON_PURE_GROUPS.any { dep.target.startsWith(it) } }.map {
            "$path depends on ${it.target} (${it.configuration}). domain:* modules are pure Kotlin: " +
                "no Android, Compose, Room or LLM-runtime libraries."
        }
        val modules = projects.filter { dep ->
            // A pack is pure Kotlin too; tests use one to run the real rules.
            val packInTests = isPack(dep.target) && isTestConfiguration(dep.configuration)
            !packInTests && PURE_KOTLIN_MODULES.none { dep.target.startsWith(it) }
        }.map {
            "$path depends on ${it.target} (${it.configuration}). domain:* modules may only use other " +
                "domain modules, :core:common, :core:model and :core:testing."
        }
        return plugins + libraries + modules
    }

    /**
     * A region pack is pure Kotlin data and rules over the pack contract: no Android, Compose, Room
     * or LLM runtime, and only `:domain:regions`, `:core:model` and `:core:common` (tests may use more).
     */
    private fun packsArePureKotlin(
        module: ModuleSnapshot,
        projects: List<DeclaredDependency>,
        externals: List<DeclaredDependency>,
    ): List<String> {
        val path = module.path
        if (!isPack(path)) return emptyList()
        val plugins = module.plugins.sorted().map {
            "$path applies plugin $it. packs:* modules are pure Kotlin: no Android, Compose or Room."
        }
        val libraries = externals.filter { dep -> NON_PURE_GROUPS.any { dep.target.startsWith(it) } }.map {
            "$path depends on ${it.target} (${it.configuration}). packs:* modules are pure Kotlin: " +
                "no Android, Compose, Room or LLM-runtime libraries."
        }
        val modules = projects.filter { !isTestConfiguration(it.configuration) && it.target !in PACK_MODULES }.map {
            "$path depends on ${it.target} (${it.configuration}). A region pack may only use :domain:regions, " +
                ":core:model and :core:common."
        }
        return plugins + libraries + modules
    }

    /**
     * The core asks the packs through `:domain:regions` and never names one: only `:app` wires
     * them. Tests may use a pack, to run the real rules.
     */
    private fun coreAndDomainNeverUsePacks(path: String, deps: List<DeclaredDependency>): List<String> {
        if (!path.startsWith(":core:") && !path.startsWith(":domain:")) return emptyList()
        return deps.filter { isPack(it.target) && !isTestConfiguration(it.configuration) }.map {
            "$path depends on ${it.target} (${it.configuration}). core:* and domain:* never depend on a " +
                "region pack; ask :domain:regions and let :app wire the packs."
        }
    }

    /** The design system knows nothing about money types; `:core:ui` connects the two. */
    private fun designSystemHasNoMoneyTypes(path: String, deps: List<DeclaredDependency>): List<String> {
        if (path != ":core:designsystem") return emptyList()
        // The screenshot-test support holds no Valo types; its own tests may use it.
        return deps.filterNot { it.target == SCREENSHOT_TESTING && it.configuration.startsWith("test") }.map {
            "$path depends on ${it.target} (${it.configuration}). The design system must not depend on " +
                "other Valo modules (they carry money and domain types); put the bridge in :core:ui."
        }
    }

    /** The Play build contains no SMS code: `:capture:sms` only goes on the `full` flavor's classpath. */
    private fun smsOnlyInFullFlavor(path: String, deps: List<DeclaredDependency>): List<String> =
        deps.filter { it.target == ":capture:sms" && !it.configuration.startsWith("full") }.map {
            "$path depends on :capture:sms through ${it.configuration}. Use a full* configuration " +
                "(e.g. fullImplementation) so the play flavor has no SMS code."
        }

    private fun isApp(path: String) = path == ":app" || path.startsWith(":app:")
}

private fun isPack(path: String) = path.startsWith(":packs:")

/** `testImplementation`, `testFixturesImplementation`, `testDebugImplementation`, `androidTestImplementation`… */
private fun isTestConfiguration(configuration: String) =
    configuration.startsWith("test") || configuration.startsWith("androidTest")
