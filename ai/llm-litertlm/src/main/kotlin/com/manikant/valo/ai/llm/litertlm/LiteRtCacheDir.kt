package com.manikant.valo.ai.llm.litertlm

import android.content.Context
import java.io.File

/**
 * Where LiteRT-LM keeps what it compiles on the first load (GPU programs, re-laid-out weights), for
 * [LiteRtLlmConfig.cacheDir] and [LiteRtEmbedderConfig.cacheDir].
 *
 * It lives under `noBackupFilesDir`, not `cacheDir`: Android may clear `cacheDir` whenever storage
 * runs low, which turns the next load back into a slow cold one, and the files are device-specific,
 * so they don't belong in a backup either.
 */
fun liteRtCacheDir(context: Context): File = File(context.noBackupFilesDir, "litertlm").apply { mkdirs() }
