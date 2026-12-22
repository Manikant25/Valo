package com.manikant.valo.feature.assistant.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.ai.assistant.ScamText
import com.manikant.valo.core.data.assistant.SafetySource
import com.manikant.valo.feature.assistant.api.ScamCheckRoute.Companion.MAX_LENGTH
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What K-03 found in a message. The rules decide it, never the model (APP_SPEC §8.3). */
internal sealed interface ScamVerdict {
    /** A known scam pattern ([rule]): the fixed scam help for the active packs ([help]). */
    data class Scam(val rule: String, val help: ScamText) : ScamVerdict

    /** No known pattern: a fixed reminder to stay careful, never "this is safe". */
    data object NoKnownPattern : ScamVerdict
}

/** K-03's state: the message being checked and, once checked, the [verdict] for exactly that text. */
internal data class ScamCheckUiState(
    val text: String = "",
    val verdict: ScamVerdict? = null,
    val checking: Boolean = false,
) {
    val canCheck: Boolean get() = text.isNotBlank() && !checking
}

/**
 * K-03 Scam check: runs a message through the active packs' scam detector, the same rules the
 * chat's safety gate and message classification use. A [shared] message (W-03) is checked at once.
 */
internal class ScamCheckViewModel(private val safety: SafetySource, shared: String? = null) : ViewModel() {

    private val mutableState = MutableStateFlow(ScamCheckUiState(text = shared.orEmpty().take(MAX_LENGTH)))
    val state: StateFlow<ScamCheckUiState> = mutableState.asStateFlow()

    private var check: Job? = null

    init {
        if (!shared.isNullOrBlank()) check()
    }

    /** A changed message has no verdict until it is checked again. */
    fun onTextChange(text: String) {
        check?.cancel()
        mutableState.update { ScamCheckUiState(text = text.take(MAX_LENGTH)) }
    }

    fun check() {
        val text = state.value.text
        if (!state.value.canCheck) return
        mutableState.update { it.copy(checking = true, verdict = null) }
        check = viewModelScope.launch {
            val current = safety.current()
            val verdict = current.scams.rule(text)?.let { ScamVerdict.Scam(it, current.help) }
                ?: ScamVerdict.NoKnownPattern
            mutableState.update { if (it.text == text) it.copy(verdict = verdict, checking = false) else it }
        }
    }
}
