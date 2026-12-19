plugins {
    alias(libs.plugins.valo.jvm.library)
}

// The India pack (PROJECT §4, SG3): pure Kotlin data and rules over the pack contract only.
dependencies {
    api(projects.domain.regions)
}
