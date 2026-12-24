pluginManagement {
    includeBuild("build-logic")
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Valo"
enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

include(":app")
include(":benchmarks")
include(":tools-cli")

include(":capture:notifications")
include(":capture:quickadd")
include(":capture:sms")
include(":capture:statements")

include(":core:common")
include(":core:data")
include(":core:database")
include(":core:datastore")
include(":core:model")
include(":core:security")
include(":core:designsystem")
include(":core:screenshot-testing")
include(":core:ui")

include(":ai:assistant")
include(":ai:llm")
include(":ai:llm-litertlm")
include(":ai:modelstore")

include(":domain:engines")
include(":domain:ingest")
include(":domain:ledger")
include(":domain:regions")
include(":domain:review")
include(":domain:tools")

include(":features:accounts:api")
include(":features:accounts:impl")
include(":features:activity:api")
include(":features:activity:impl")
include(":features:alerts:api")
include(":features:alerts:impl")
include(":features:assistant:api")
include(":features:assistant:impl")
include(":features:debug:api")
include(":features:debug:impl")
include(":features:home:api")
include(":features:home:impl")
include(":features:lock:api")
include(":features:lock:impl")
include(":features:onboarding:api")
include(":features:onboarding:impl")
include(":features:plan:api")
include(":features:plan:impl")
include(":features:settings:api")
include(":features:settings:impl")
include(":features:widgets:api")
include(":features:widgets:impl")

include(":lint-rules")
include(":packs:india")

include(":spikes:llm-bench")
