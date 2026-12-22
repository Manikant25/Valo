package com.manikant.valo.core.model

import kotlin.time.Instant

/**
 * Something the user asked Valo to keep in mind ("8,000 to Ramesh is rent"), saved from the chat
 * or added in "What Valo knows" (APP_SPEC §6, K-04). The relevant notes go into a question's
 * prompt. Notes are the user's own words: they are kept apart from the ledger, so a rebuild never
 * touches them, and only the user edits or deletes them.
 */
data class UserNote(val id: String, val text: String, val createdAt: Instant)
