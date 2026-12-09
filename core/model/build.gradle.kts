plugins {
    alias(libs.plugins.valo.jvm.library)
}

dependencies {
    api(projects.core.common)
    api(libs.kotlinx.datetime)
}
