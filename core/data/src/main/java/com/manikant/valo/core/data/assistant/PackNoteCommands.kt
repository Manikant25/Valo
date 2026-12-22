package com.manikant.valo.core.data.assistant

import com.manikant.valo.ai.assistant.NoteCommand
import com.manikant.valo.core.data.regions.RegionPackSource
import com.manikant.valo.domain.regions.ActiveRegions
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** "Remember that…" with the core's cues and each active pack's, made again when the packs change. */
class PackNoteCommands(private val regions: RegionPackSource) : NoteCommandSource {

    private val lock = Mutex()
    private var current: Pair<Set<String>, NoteCommand>? = null

    override suspend fun command(): NoteCommand {
        val active = regions.activeRegions()
        return lock.withLock {
            current?.takeIf { it.first == active.ids }?.second
                ?: command(active).also { current = active.ids to it }
        }
    }

    companion object {
        fun command(active: ActiveRegions): NoteCommand = NoteCommand(active.packs.flatMap { it.noteCues })
    }
}
