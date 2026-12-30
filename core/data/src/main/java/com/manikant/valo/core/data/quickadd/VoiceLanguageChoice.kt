package com.manikant.valo.core.data.quickadd

/** Which on-device speech model to listen with, from what the phone's recognizer reports. */
internal sealed interface VoiceLanguageChoice {
    /** A model for [tag] is on the phone: listen with it. */
    data class Listen(val tag: String) : VoiceLanguageChoice

    /** A model for [tag] can be downloaded by the phone; none of this language is there yet. */
    data class Download(val tag: String) : VoiceLanguageChoice

    /** The phone is already downloading a model for this language. */
    data object Downloading : VoiceLanguageChoice

    /** No model for this language, now or to download. */
    data object Unavailable : VoiceLanguageChoice
}

/**
 * The model for [wanted] (BCP 47, such as `en-GB`), or failing that one of the same language:
 * a phone in British English whose recognizer has only US English listens in US English, as the
 * words are the same. An installed model always wins over a download; [wanted] itself wins
 * among equals, then the same tags in a fixed order. Tags compare without case and with `_` read
 * as `-`.
 */
internal fun chooseVoiceLanguage(
    wanted: String,
    installed: Collection<String>,
    pending: Collection<String>,
    supported: Collection<String>,
): VoiceLanguageChoice {
    val target = normalized(wanted)
    val language = target.substringBefore('-')
    fun pick(tags: Collection<String>): String? {
        val sameLanguage = tags.filter { normalized(it).substringBefore('-') == language }
        return sameLanguage.firstOrNull { normalized(it) == target } ?: sameLanguage.minByOrNull(::normalized)
    }
    val ready = pick(installed)
    val download = pick(supported)
    return when {
        ready != null -> VoiceLanguageChoice.Listen(ready)
        pick(pending) != null -> VoiceLanguageChoice.Downloading
        download != null -> VoiceLanguageChoice.Download(download)
        else -> VoiceLanguageChoice.Unavailable
    }
}

private fun normalized(tag: String): String = tag.replace('_', '-').lowercase()
