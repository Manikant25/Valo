package com.manikant.valo.buildlogic.releasecheck

/**
 * What a release APK of Valo must not contain: the debug-only developer screens, the LLM
 * playground and its runtime, and the synthetic fixtures and prompts packaged for them. Pure
 * logic, so it can be unit-tested without Gradle; [CheckReleaseContentsTask] feeds it each APK.
 */
object ReleaseContentRules {

    /** Asset folders only debug builds package (`packageFixtureAssets`, `packagePlaygroundAssets`). */
    val FORBIDDEN_ASSET_DIRS = listOf("assets/fixtures/", "assets/playground/")

    /** LiteRT-LM's JNI library, which only the playground's runtime brings in. */
    private val FORBIDDEN_NATIVE_LIB = Regex("""^lib/[^/]+/liblitertlm[^/]*\.so$""")

    /**
     * Text that appears in the dex files if debug-only code made it in: package paths (kept as
     * class names by keep rules or JNI, and as strings) and a literal the playground shows.
     */
    val FORBIDDEN_DEX_STRINGS = listOf(
        "com/google/ai/edge/litertlm",
        "com/manikant/valo/ai/llm/litertlm",
        "com/manikant/valo/feature/debug",
        "adb push ~/.cache/valo-models",
    )

    /**
     * One message per problem in an APK with [entries] (zip entry names) whose dex files read as
     * [dexFiles] (name to bytes); empty when it is clean.
     */
    fun check(entries: List<String>, dexFiles: Map<String, ByteArray>): List<String> = buildList {
        entries.filter { entry -> FORBIDDEN_ASSET_DIRS.any(entry::startsWith) }.forEach {
            add("$it: debug-only asset")
        }
        entries.filter(FORBIDDEN_NATIVE_LIB::matches).forEach { add("$it: the LLM runtime's native library") }
        dexFiles.forEach { (name, bytes) ->
            val text = String(bytes, Charsets.ISO_8859_1)
            FORBIDDEN_DEX_STRINGS.filter { it in text }.forEach { add("$name contains \"$it\"") }
        }
    }
}
