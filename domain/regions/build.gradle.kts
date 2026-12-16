plugins {
    alias(libs.plugins.valo.jvm.library)
}

// The region-pack contract (PROJECT §4, §13): pure Kotlin, so packs stay plain data and rules.
dependencies {
    api(projects.core.model)
}
