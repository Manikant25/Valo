plugins {
    alias(libs.plugins.valo.android.library)
}

android {
    namespace = "com.manikant.valo.core.security"
}

dependencies {
    implementation(platform(libs.koin.bom))
    implementation(libs.koin.android)
    // Argon2id for the backup passphrase (SealedArchive); only Argon2BytesGenerator is used.
    implementation(libs.bouncycastle.bcprov)
}
