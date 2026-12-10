plugins {
    alias(libs.plugins.valo.jvm.library)
}

dependencies {
    api(projects.core.common)
    api(libs.kotlinx.datetime)
    // TransactionSource exposes Flow.
    api(libs.kotlinx.coroutines.core)
}
