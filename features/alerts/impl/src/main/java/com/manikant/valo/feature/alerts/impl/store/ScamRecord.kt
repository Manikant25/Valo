package com.manikant.valo.feature.alerts.impl.store

import com.manikant.valo.core.model.SourceType
import com.manikant.valo.feature.alerts.impl.engine.ScamAlert
import kotlinx.serialization.Serializable
import kotlin.time.Instant

/**
 * What the inbox keeps of a scam message after the process ends: the rule it matched, its sender
 * and when it arrived. Never its text (PROJECT §6): message text lives in memory only.
 */
@Serializable
data class ScamRecord(
    val id: String,
    val rule: String,
    val sender: String,
    val source: SourceType,
    val receivedAtMillis: Long,
) {
    fun toAlert() = ScamAlert(id, Instant.fromEpochMilliseconds(receivedAtMillis), rule, sender, source)
}
