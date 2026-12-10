package com.manikant.valo.spikes.llmbench

import kotlin.random.Random

/**
 * Fictional merchant strings in the shapes they take in Indian bank and UPI messages: display
 * names, card POS descriptors, UPI VPAs and UPI narrations. All names are made up by combining
 * two word lists; no real merchant data.
 */
object MerchantCorpus {

    data class Entry(val merchantId: Int, val text: String)

    private val first = listOf(
        "Zen", "Tiffin", "Nova", "Saffron", "Kestrel", "Brew", "Ride", "Lumo", "Pavo", "Quill",
        "Tara", "Vela", "Orchid", "Mango", "Kumkum", "Copper", "Neem", "Tulsi", "Banyan", "Coral",
        "Ember", "Juniper", "Lotus", "Monsoon", "Pebble",
    )
    private val second = listOf(
        "Basket", "Trail", "Mart", "Kitchen", "Rides", "Pharma", "Cafe", "Bazaar", "Fuels", "Telecom",
        "Stores", "Bakers", "Clinic", "Tutors", "Cinemas", "Travels", "Grocers", "Optics", "Salon", "Books",
    )
    private val cities = listOf("BLR", "MUM", "DEL", "HYD", "PUN", "CHN")
    private val banks = listOf("zenora", "tidewell", "kestrel")

    /** Number of distinct merchants ([first] x [second]). */
    val merchantCount: Int get() = first.size * second.size

    fun name(merchantId: Int): String = "${first[merchantId / second.size]} ${second[merchantId % second.size]}"

    /** Shapes a merchant name can take; [Format.Plain] is the clean display name. */
    enum class Format { Plain, Pos, Vpa, UpiNarration }

    fun render(merchantId: Int, format: Format, random: Random): String {
        val words = name(merchantId).split(" ")
        val joined = words.joinToString("")
        return when (format) {
            Format.Plain -> words.joinToString(" ")
            Format.Pos -> "${joined.uppercase()}*${cities.random(random)}"
            Format.Vpa -> "${joined.lowercase()}.pay@${banks.random(random)}"
            Format.UpiNarration -> "UPI/${words.joinToString(" ").uppercase()}/${random.nextInt(NARRATION_REF)}"
        }
    }

    /**
     * [size] distinct strings: every merchant's plain name, then other formats chosen at random
     * until the corpus is full. The same [seed] always gives the same corpus.
     */
    fun corpus(size: Int = DEFAULT_SIZE, seed: Int = DEFAULT_SEED): List<Entry> {
        require(size in merchantCount..merchantCount * Format.entries.size) { "size out of range: $size" }
        val random = Random(seed)
        val entries = LinkedHashMap<String, Entry>()
        for (id in 0 until merchantCount) {
            val text = render(id, Format.Plain, random)
            entries[text] = Entry(id, text)
        }
        val others = listOf(Format.Pos, Format.Vpa, Format.UpiNarration)
        while (entries.size < size) {
            val id = random.nextInt(merchantCount)
            val text = render(id, others.random(random), random)
            entries.putIfAbsent(text, Entry(id, text))
        }
        return entries.values.toList()
    }

    /**
     * Noisy lookups for the nearest-neighbour check: POS descriptors and VPAs of [count] merchants,
     * drawn with a different seed so most are not in the corpus word for word.
     */
    fun queries(count: Int, seed: Int = DEFAULT_SEED + 1): List<Entry> {
        val random = Random(seed)
        return (0 until merchantCount).shuffled(random).take(count).map { id ->
            val format = if (random.nextBoolean()) Format.Pos else Format.Vpa
            Entry(id, render(id, format, random))
        }
    }

    const val DEFAULT_SIZE = 1_000
    private const val DEFAULT_SEED = 2026
    private const val NARRATION_REF = 1_000_000
}
