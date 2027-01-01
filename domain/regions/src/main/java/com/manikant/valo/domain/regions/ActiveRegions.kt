package com.manikant.valo.domain.regions

import com.manikant.valo.core.model.Merchant
import kotlinx.datetime.Month

/**
 * The packs the user has on, as one view for the core. Several may be active at once (an expat
 * banking at home and abroad); with none, only the generic rules apply and every message the
 * generic rules can't settle goes to the model or to review.
 *
 * Packs are kept in id order, so every lookup is deterministic whatever order they were chosen in.
 */
class ActiveRegions(packs: Collection<RegionPack>) {

    val packs: List<RegionPack> = packs.distinctBy { it.id }.sortedBy { it.id }

    val ids: Set<String> = this.packs.mapTo(linkedSetOf()) { it.id }

    val isEmpty: Boolean get() = packs.isEmpty()

    /** The pack whose sender scheme recognises [sender] and the code it reads, first by id. */
    fun senderOf(sender: String): Pair<RegionPack, String>? =
        packs.firstNotNullOfOrNull { pack -> pack.senders.code(sender)?.let { pack to it } }

    /** The entity code of an SMS sender any active pack recognises (`VM-HDFCBK-S` → `HDFCBK`). */
    fun senderCode(sender: String): String? = senderOf(sender)?.second

    /** The short bank name for a sender code (`HDFCBK` → `HDFC`), if a pack knows it. */
    fun bankName(code: String): String? = packs.firstNotNullOfOrNull { it.banks[code] }

    val classifierRules: List<ClassifierRule> = this.packs.flatMap { it.classifier.rules }
    val amountPatterns: List<Regex> = this.packs.mapNotNull { it.classifier.amount }
    val gluedAmountMarkers: List<Regex> = this.packs.mapNotNull { it.classifier.gluedAmountMarker }
    val moneyVerbs: List<Regex> = this.packs.mapNotNull { it.classifier.moneyVerbs }
    val reversalWords: List<Regex> = this.packs.mapNotNull { it.classifier.reversalWords }

    /** The packs' rail names: UPI, NEFT… */
    val railNames: List<String> = this.packs.flatMap { it.rails.names }.distinct()
    val handleNoise: Set<String> = this.packs.flatMapTo(linkedSetOf()) { it.rails.handleNoise }
    val referenceWords: List<Regex> = this.packs.mapNotNull { it.rails.referenceWords }
    val storedValues: List<StoredValueRail> = this.packs.mapNotNull { it.rails.storedValue }
    val billPayApps: List<BillPayApps> = this.packs.mapNotNull { it.rails.billPayApps }

    /** Every pack's seed merchants, first pack first. */
    val merchantSeeds: List<Merchant> = this.packs.flatMap { it.merchants.seeds }
    val businessWords: Set<String> = this.packs.flatMapTo(linkedSetOf()) { it.merchants.businessWords }
    val gateways: Set<String> = this.packs.flatMapTo(linkedSetOf()) { it.merchants.gateways }
    val channelPrefixes: Set<String> = this.packs.flatMapTo(linkedSetOf()) { it.merchants.channelPrefixes }
    val personTitles: Set<String> = this.packs.flatMapTo(linkedSetOf()) { it.merchants.personTitles }
    val investmentPayees: List<Regex> = this.packs.mapNotNull { it.merchants.investmentPayees }

    val railNarrations: List<Regex> = this.packs.flatMap { it.statements.railNarrations }
    val namedNarrations: List<Regex> = this.packs.flatMap { it.statements.namedNarrations }

    val notificationApps: Set<String> = this.packs.flatMapTo(linkedSetOf()) { it.notificationApps }

    /**
     * The month the financial year starts in: the one pack's, or the packs' when they agree;
     * January (the calendar year) with none, or with packs that differ.
     */
    val financialYearStart: Month
        get() = packs.map { it.defaults.financialYearStart }.distinct().singleOrNull() ?: Month.JANUARY

    /** The scam text to show: the one pack's, or the generic text when none or several are active. */
    val scamHelp: ScamHelp get() = packs.singleOrNull()?.safety ?: ScamHelp.GENERIC

    override fun toString(): String = "ActiveRegions$ids"

    companion object {
        /** No pack: generic rules, then the model, then learned templates, then review. */
        val NONE = ActiveRegions(emptyList())
    }
}
