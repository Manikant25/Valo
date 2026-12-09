package com.manikant.valo.core.database.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Something the user told the assistant to remember, with its text embedding for retrieval
 * (brute-force cosine in Kotlin; no vector index at v1 scale). [embedding] is little-endian
 * float32, written and read with [com.manikant.valo.core.database.mapper.toEmbeddingBlob] and
 * [com.manikant.valo.core.database.mapper.toEmbedding].
 *
 * Not a data class: arrays compare by identity there, so equality is spelled out by content.
 */
@Entity(tableName = "user_notes")
class UserNoteEntity(@PrimaryKey val id: String, val text: String, val embedding: ByteArray) {
    override fun equals(other: Any?): Boolean = other is UserNoteEntity &&
        other.id == id &&
        other.text == text &&
        other.embedding.contentEquals(embedding)

    override fun hashCode(): Int =
        (id.hashCode() * HASH_PRIME + text.hashCode()) * HASH_PRIME + embedding.contentHashCode()

    override fun toString(): String = "UserNoteEntity(id=$id, ${embedding.size} embedding bytes)"

    private companion object {
        const val HASH_PRIME = 31
    }
}
