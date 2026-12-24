package com.manikant.valo.domain.regions.formats

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.TxnKind

/** Where a format arrives: an SMS from a registered sender, or an app notification. */
enum class Channel { SMS, APP }

/** What a format describes, and for transactions, which way money moved and the kind its words give away. */
sealed interface Shape {
    class Transaction(val direction: Direction, val kind: (Groups) -> TxnKind) : Shape

    data object CardStatement : Shape

    data object UpcomingMandateDebit : Shape
}

/** The named groups of one match; a name the pattern doesn't define reads as absent. */
class Groups(private val match: MatchResult, private val names: Set<String>) {
    operator fun get(name: String): String? = if (name in names) match.groups[name]?.value?.trim() else null

    /** A group outside any optional part of the pattern: a match always captures it. */
    fun required(name: String): String = get(name).orEmpty()
}

/**
 * One known message format of a region pack: a full-match regex whose named groups are the
 * extraction fields. [senders] limits an SMS format to the sender codes of the bank that prints it
 * (as the pack's [com.manikant.valo.domain.regions.SenderScheme] reads them, and matched by its
 * [com.manikant.valo.domain.regions.SenderScheme.sentBy]); empty means any sender the scheme
 * recognises.
 *
 * Group names: `amount`, `balance` (for a card, the available limit), `date`, `account` (last
 * four digits), `merchant`, `ref`; a shape's kind function may read others (`mode`, `refund`);
 * `total`, `min`, `due` and `mandate` belong to notices.
 */
class MessageFormat(
    /** The catalogue format id (`evals/formats/catalogue.json`). */
    val formatId: String,
    val channel: Channel,
    val shape: Shape,
    pattern: String,
    val senders: Set<String> = emptySet(),
) {
    private val regex = Regex(pattern)
    private val names = GROUP_NAME.findAll(pattern).map { it.groupValues[1] }.toSet()

    fun match(text: String): Groups? = regex.matchEntire(text)?.let { Groups(it, names) }

    private companion object {
        val GROUP_NAME = Regex("""\(\?<([A-Za-z][A-Za-z0-9]*)>""")
    }
}
