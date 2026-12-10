package com.manikant.valo.domain.ingest.text

/**
 * A field a format may leave out. Absent reads as [value] `null`; present but unreadable is no
 * [Optional] at all, so the caller drops the whole reading instead of dropping the field.
 */
internal class Optional<out T>(val value: T?) {
    companion object {
        fun <T> read(printed: String?, parse: (String) -> T?): Optional<T>? =
            if (printed == null) Optional(null) else parse(printed)?.let { Optional(it) }
    }
}
