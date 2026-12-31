package com.manikant.valo.core.data.portability

/**
 * Settings a feature keeps in its own store rather than in the app preferences (the alerts' switches
 * and quiet hours, #243 QA-63), carried in an archive's settings line under [key]. Bound in Koin by
 * the feature that owns them; the backup asks every bound section.
 *
 * The JSON is the section's own, under names that are part of the archive format: a section reads
 * what it knows and skips the rest, like [ArchiveSettings].
 */
interface ArchiveSettingsSection {
    /** The settings line's key, unique among sections and the preferences' own names. */
    val key: String

    /** The section's settings as a JSON object, or null to leave it out. */
    suspend fun export(): String?

    /** Puts back the settings [export] wrote, on the restoring phone. */
    suspend fun restore(json: String)
}
