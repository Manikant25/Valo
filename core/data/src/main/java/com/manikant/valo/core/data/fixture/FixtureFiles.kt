package com.manikant.valo.core.data.fixture

import android.content.res.AssetManager
import java.io.File
import java.io.FileNotFoundException

/**
 * Read access to the synthetic generator's v1 fixtures (`evals/fixtures/v1`). Debug builds carry
 * them as assets under [AssetFixtureFiles.ROOT]; tests read the repository's files. Release builds
 * have none, so [exists] is `false` for every persona.
 */
interface FixtureFiles {

    /** The text of [path] under the v1 root (`salaried/messages.jsonl`), or `null` if it isn't there. */
    fun read(path: String): String?

    fun exists(path: String): Boolean
}

/** Fixtures packaged as assets (debug builds only; see `:features:debug:impl`). */
class AssetFixtureFiles(private val assets: AssetManager) : FixtureFiles {

    override fun read(path: String): String? = try {
        assets.open("$ROOT/$path").bufferedReader().use { it.readText() }
    } catch (_: FileNotFoundException) {
        null
    }

    override fun exists(path: String): Boolean = try {
        assets.open("$ROOT/$path").close()
        true
    } catch (_: FileNotFoundException) {
        false
    }

    companion object {
        const val ROOT = "fixtures/v1"
    }
}

/** Fixtures read from a directory, for JVM tests. */
class DirectoryFixtureFiles(private val root: File) : FixtureFiles {

    override fun read(path: String): String? = File(root, path).takeIf { it.isFile }?.readText()

    override fun exists(path: String): Boolean = File(root, path).isFile
}
