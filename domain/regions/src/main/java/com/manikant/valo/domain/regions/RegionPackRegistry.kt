package com.manikant.valo.domain.regions

/**
 * What the phone says about where its user banks. None of these needs a permission: the SIM's
 * and the network's country, and the region of the device locale. All are ISO 3166-1 alpha-2,
 * any case; blanks are ignored.
 */
data class RegionSignals(
    /** Both SIMs on a dual-SIM phone. */
    val simCountries: List<String> = emptyList(),
    val networkCountry: String? = null,
    val localeCountry: String? = null,
)

/**
 * The packs bundled with the app (PROJECT §4, "Choosing packs"). Which are active comes from the
 * user's setting; until they choose, from the phone's [RegionSignals]. Several can be active.
 */
class RegionPackRegistry(available: Collection<RegionPack>) {

    val available: List<RegionPack> = available.sortedBy { it.id }

    init {
        require(this.available.map { it.id }.toSet().size == this.available.size) { "pack ids must be unique" }
    }

    fun pack(id: String): RegionPack? = available.firstOrNull { it.id == id }

    /** The packs for [signals]: every pack covering the SIM, network or locale country. Empty when none does. */
    fun suggest(signals: RegionSignals): Set<String> {
        val countries = (signals.simCountries + listOfNotNull(signals.networkCountry, signals.localeCountry))
            .map { it.trim().uppercase() }
            .filter { it.isNotEmpty() }
            .toSet()
        return available.filter { pack -> pack.countries.any { it in countries } }.mapTo(linkedSetOf()) { it.id }
    }

    /**
     * The active packs: the user's [chosen] ids when they have chosen (an empty choice is a valid
     * "no pack"), else the ones [signals] suggest. Ids of packs this build doesn't bundle are ignored.
     */
    fun active(chosen: Set<String>?, signals: RegionSignals): ActiveRegions = select(chosen ?: suggest(signals))

    /** The bundled packs among [ids]. */
    fun select(ids: Set<String>): ActiveRegions = ActiveRegions(available.filter { it.id in ids })

    /**
     * Packs that are off but recognise [sender]: Valo can offer to turn one on when messages
     * arrive from its senders.
     */
    fun inactiveFor(sender: String, active: ActiveRegions): List<RegionPack> =
        available.filter { it.id !in active.ids && it.senders.code(sender) != null }
}
