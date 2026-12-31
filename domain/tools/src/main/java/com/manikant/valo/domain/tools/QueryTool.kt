package com.manikant.valo.domain.tools

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.SpendEngine
import com.manikant.valo.domain.ledger.merchant.Categories
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.math.roundToLong

/**
 * `query_money` (#270): one composable question over the ledger. Kotlin picks the transactions
 * (range, direction or kind, include and exclude filters, amounts) and works out the one figure
 * asked for, with the groups or rows that go with it; the model only copies the strings.
 *
 * - **Out** (the default) reads the Spent view: purchases, EMIs, fees and interest charged, less
 *   refunds, so its sum is `get_total_spend`'s. Counts, medians, minimums, maximums and rows read
 *   single spends (refunds left out).
 * - **In** reads income and interest that reached money the user holds; **both** gives what came
 *   in, what was spent, the net and the savings rate.
 * - A **kind** reads those transactions whatever the Spent view counts (refunds, failed payments,
 *   moves between own accounts, cash withdrawn…).
 *
 * Amounts are in the home currency at each day's rate; one without a rate is left out and said.
 */
@Suppress("TooManyFunctions") // Selection, the figure, groups, rows and baselines of one query.
internal class QueryTool(
    private val ledger: ToolLedger,
    private val scope: ToolScope,
    private val text: ResultText,
    /** The question's terms, for "food vs shopping" side by side. */
    private val terms: QuestionTerms = QuestionTerms.NONE,
) {

    private val snapshot = ledger.snapshot
    private val home: Currency = snapshot.homeCurrency
    private val engine = SpendEngine(snapshot)

    /** One transaction as the query counts it: its signed amount in the home currency. */
    private class Row(val txn: Transaction, val date: LocalDate, val amount: Money)

    fun query(call: ValidCall): JsonObject {
        val spec = call.range()
        val range = scope.resolve(spec) ?: return rangeUnavailable(spec)
        val q = Query.of(call, home)
        val rows = rows(q, range)
        return buildJsonObject {
            put("range", RangeWire.encode(spec))
            put("period", text.period(range))
            put("direction", q.kind?.direction?.let { if (it == Direction.CREDIT) "in" else "out" } ?: q.direction.wire)
            q.kind?.let { put("kind", it.wire) }
            put("metric", label(q))
            if (q.direction == QueryDirection.BOTH && q.kind == null) {
                both(q, range)
            } else {
                figure(q, rows, range)
                leftOut(q, range)
                groups(q, rows)
                q.vs?.let { baseline(q, it, range) }
            }
            // Rows for "the biggest five"; a grouped question's sort orders its groups instead.
            if ((q.sort != null || q.limit != null) && q.groupBy == null) rowsOut(q, rows)
        }
    }

    // --- Which transactions count. ---

    private fun rows(q: Query, range: DateRange): List<Row> {
        val raw = snapshot.within(range).filter { q.keeps(it) }
        val rows = raw.mapNotNull { txn -> signed(q, txn)?.let { amount -> toRow(txn, amount) } }
        return rows.filter { q.inAmount(it.amount) }
    }

    /** What [txn] adds, in its own currency: null when the query doesn't count it. */
    private fun signed(q: Query, txn: Transaction): Money? {
        val kind = q.kind
        return when {
            kind != null -> txn.amount.takeIf { txn.kind in kind.kinds && txn.direction == kind.direction }
            q.direction == QueryDirection.IN -> txn.amount.takeIf { isIncome(txn) }
            else -> spend(txn)
        }
    }

    private fun isIncome(txn: Transaction) =
        txn.direction == Direction.CREDIT && txn.kind in EARNED && snapshot.holdsMoney(txn.instrumentId)

    private fun spend(txn: Transaction): Money? = when {
        txn.direction == Direction.DEBIT && txn.kind in SpendEngine.SPENDING -> txn.amount
        txn.direction == Direction.CREDIT && txn.kind == TxnKind.REFUND -> -txn.amount
        else -> null
    }

    private fun toRow(txn: Transaction, amount: Money): Row? {
        val date = snapshot.dateOf(txn)
        return snapshot.toHome(amount, date)?.let { Row(txn, date, it) }
    }

    private fun Query.keeps(txn: Transaction): Boolean =
        (include == null || scope.matches(txn, include)) && (exclude == null || !excluded(txn, exclude))

    /** Left out when any excluded value matches it: a category, merchant, instrument, channel or currency. */
    private fun excluded(txn: Transaction, f: ToolFilter): Boolean = listOf(
        ToolFilter(categories = f.categories),
        ToolFilter(merchants = f.merchants),
        ToolFilter(instruments = f.instruments),
        ToolFilter(channels = f.channels),
        ToolFilter(currencies = f.currencies),
    ).filter { it != ToolFilter() }.any { scope.matches(txn, it) }

    // --- The figure. ---

    private fun JsonObjectBuilder.figure(q: Query, rows: List<Row>, range: DateRange) {
        val total = rows.sumOf(home) { it.amount }
        val singles = if (q.kind == null &&
            q.direction == QueryDirection.OUT
        ) {
            rows.filter { it.amount.minor > 0 }
        } else {
            rows
        }
        put("total", text.money(total))
        put("count", singles.size)
        when (q.metric) {
            QueryMetric.SUM -> put("value", text.money(total))

            QueryMetric.COUNT -> put("value", singles.size)

            QueryMetric.AVG -> average(q, total, singles, range)

            QueryMetric.MEDIAN -> median(singles)

            QueryMetric.MIN -> single(singles.minByOrNull { it.amount.minor })

            QueryMetric.MAX -> single(singles.maxByOrNull { it.amount.minor })

            QueryMetric.SHARE -> if (q.groupBy != null &&
                q.limit != null
            ) {
                topShare(q, rows, total)
            } else {
                share(total, range)
            }
        }
        notConverted(q, range)
    }

    /**
     * What the exclusion took out of a spend total (`left_out`): "excluding rent" over a month
     * with no rent leaves the total as it was, and the answer should say so rather than sound as
     * if something was taken out.
     */
    private fun JsonObjectBuilder.leftOut(q: Query, range: DateRange) {
        val exclude = q.exclude ?: return
        if (q.kind != null || q.direction != QueryDirection.OUT) return
        val out = snapshot.within(range)
            .filter { (q.include == null || scope.matches(it, q.include)) && excluded(it, exclude) }
            .mapNotNull { txn -> spend(txn)?.let { toRow(txn, it) } }
            .filter { q.inAmount(it.amount) }
        put("left_out", text.money(out.sumOf(home) { it.amount }))
    }

    private fun JsonObjectBuilder.average(q: Query, total: Money, singles: List<Row>, range: DateRange) {
        val per = q.per
        if (per == null) {
            if (singles.isEmpty()) none() else put("value", text.money(divide(total, singles.size.toDouble())))
            return
        }
        put("value", text.money(divide(total, range.days / per.days)))
        put("days", range.days)
    }

    private fun JsonObjectBuilder.share(total: Money, range: DateRange) {
        val all = snapshot.within(range).mapNotNull { txn ->
            spend(txn)?.let { toRow(txn, it) }
        }.sumOf(home) { it.amount }
        val pct = text.percent(total, all)
        if (pct == null) none() else put("value", "$pct%")
        put("of_total", text.money(all))
    }

    /**
     * The share of the [Query.limit] biggest groups ("what share of my spending is my top 3
     * categories"): their total over the whole. Without it the share of everything said 100%.
     */
    private fun JsonObjectBuilder.topShare(q: Query, rows: List<Row>, total: Money) {
        val group = checkNotNull(q.groupBy)
        val top = rows.groupBy { key(group, it) }.mapValues { (_, items) -> items.sumOf(home) { it.amount } }
            .values.sortedDescending().take(checkNotNull(q.limit))
        val pct = text.percent(top.fold(Money.zero(home)) { acc, m -> acc + m }, total)
        if (pct == null) none() else put("value", "$pct%")
        put("of_total", text.money(total))
    }

    /** The middle payment, or the halfway point between the middle two when there's an even number. */
    private fun JsonObjectBuilder.median(singles: List<Row>) {
        val sorted = singles.sortedBy { it.amount.minor }
        if (sorted.isEmpty()) {
            none()
            return
        }
        val mid = sorted.size / 2
        val value = if (sorted.size % 2 == 1) {
            sorted[mid].amount
        } else {
            val low = sorted[mid - 1].amount
            Money(
                (low.minor + sorted[mid].amount.minor).let {
                    if (it % 2 ==
                        0L
                    ) {
                        it / 2
                    } else {
                        (it + 1) / 2
                    }
                },
                low.currency,
            )
        }
        put("value", text.money(value))
    }

    private fun JsonObjectBuilder.none() = put("value", "none")

    private fun JsonObjectBuilder.single(row: Row?) {
        if (row == null) none() else put("value", text.money(row.amount))
    }

    private fun JsonObjectBuilder.both(q: Query, range: DateRange) {
        val inRows = snapshot.within(range).filter { q.keeps(it) && isIncome(it) }.mapNotNull { toRow(it, it.amount) }
        val outRows = rows(q.copy(direction = QueryDirection.OUT), range)
        val moneyIn = inRows.sumOf(home) { it.amount }
        val spent = outRows.sumOf(home) { it.amount }
        val net = moneyIn - spent
        put("money_in", text.money(moneyIn))
        put("spent", text.money(spent))
        put("net", text.money(net))
        put("value", text.money(net))
        // A rate below -100% (spent many times what came in) says income isn't reaching the
        // accounts Valo reads, not how much was saved: it is left out and the reason said.
        text.percent(net, moneyIn)?.takeIf { it >= -FULL_PERCENT }?.let { put("savings_rate", "$it%") }
        if (moneyIn.minor * 2 < spent.minor) {
            put(
                "money_in_note",
                "Only ${text.money(moneyIn)} came in to the accounts Valo reads, so this may not be your real saving.",
            )
        }
    }

    private fun JsonObjectBuilder.notConverted(q: Query, range: DateRange) {
        val missing = snapshot.within(range).filter { q.keeps(it) }
            .mapNotNull { txn -> signed(q, txn)?.takeIf { snapshot.toHome(it, snapshot.dateOf(txn)) == null } }
        notConverted("not_converted", missing, text)
    }

    // --- Groups, rows and baselines. ---

    private fun JsonObjectBuilder.groups(q: Query, rows: List<Row>) {
        val group = q.groupBy ?: return
        val grouped = rows.groupBy { key(group, it) }
        val sums = grouped.mapValues { (_, items) -> items.sumOf(home) { it.amount } }
        // "Which card do I use least": how often, not how much.
        val counts = grouped.mapValues { (_, items) -> items.count { it.amount.minor > 0 } }
        val byCount = q.metric == QueryMetric.COUNT
        val ordered = ordered(q, group, sums, counts)
        // "My top 5 merchants": the five the question asked for, not every group.
        putJsonArray("by_${group.wire}") {
            ordered.take(q.limit ?: MAX_GROUPS).forEach { (key, amount) ->
                addJsonObject {
                    put("name", name(group, key))
                    put("amount", text.money(amount))
                    put("count", counts.getValue(key))
                }
            }
        }
        // Asked for the biggest or smallest group: the first one, said on its own.
        if (q.sort != null && group != QueryGroup.MONTH) {
            ordered.firstOrNull()?.let { (key, amount) ->
                val often = if (byCount) "${counts.getValue(key)} payments, " else ""
                // The smallest group is "least", never "top": the fallback sentence said "the most:" for it.
                val first = if (q.sort == QuerySort.SMALLEST) "least" else "top"
                put(first, "${said(group, key)}: $often${text.money(amount)}")
            }
        }
        if (group == QueryGroup.MONTH && q.sort != null && ordered.size > 1) {
            val highest = ordered.maxBy { it.second }
            // A month still running isn't the cheapest one.
            val running = name(group, monthKey(ledger.today))
            val lowest = ordered.filter { name(group, it.first) != running }.ifEmpty { ordered }.minBy { it.second }
            put("highest", "${name(group, highest.first)}: ${text.money(highest.second)}")
            put("lowest", "${name(group, lowest.first)}: ${text.money(lowest.second)}")
        }
        if (group == QueryGroup.WEEKDAY) {
            put("weekends", text.money(rows.filter { weekend(it.date) }.sumOf(home) { it.amount }))
            put("weekdays", text.money(rows.filterNot { weekend(it.date) }.sumOf(home) { it.amount }))
        }
    }

    /**
     * The groups in the order asked: time groups in time order unless sorted, by how often for a
     * count ("which card do I use least"), else by amount.
     */
    private fun ordered(
        q: Query,
        group: QueryGroup,
        sums: Map<String, Money>,
        counts: Map<String, Int>,
    ): List<Pair<String, Money>> {
        val all = sums.toList()
        val smallest = q.sort == QuerySort.SMALLEST
        return when {
            group in TIME_GROUPS && q.sort == null -> all.sortedBy { it.first }
            q.metric == QueryMetric.COUNT && smallest -> all.sortedBy { counts.getValue(it.first) }
            q.metric == QueryMetric.COUNT -> all.sortedByDescending { counts.getValue(it.first) }
            smallest -> all.sortedBy { it.second }
            else -> all.sortedByDescending { it.second }
        }
    }

    /** [name] as a sentence says it: a user's own category reads as its words ("vegetable seller"). */
    private fun said(group: QueryGroup, key: String): String =
        if (group == QueryGroup.CATEGORY && Categories.isUser(key)) Categories.name(key) else name(group, key)

    private fun key(group: QueryGroup, row: Row): String = when (group) {
        QueryGroup.CATEGORY -> engine.categoryOf(row.txn)

        QueryGroup.MERCHANT -> text.payee(row.txn) ?: UNKNOWN

        QueryGroup.INSTRUMENT -> text.instrument(row.txn.instrumentId)

        QueryGroup.CHANNEL -> ToolChannel.of(scope.channelOf(row.txn)).wire

        QueryGroup.CURRENCY -> row.txn.amount.currency.code

        // Time groups' keys sort in time order; name() writes them for the user.
        QueryGroup.MONTH -> monthKey(row.date)

        QueryGroup.WEEK -> monday(row.date).toString()

        QueryGroup.WEEKDAY -> row.date.dayOfWeek.ordinal.toString()

        QueryGroup.TERM -> terms.terms.firstOrNull { term ->
            scope.matches(row.txn, ToolFilter(categories = term.includedCategories, merchants = term.includedMerchants))
        }?.phrase?.lowercase() ?: OTHER
    }

    private fun monthKey(date: LocalDate): String =
        "${date.year}-${(date.month.ordinal + 1).toString().padStart(2, '0')}"

    private fun name(group: QueryGroup, key: String): String = when (group) {
        QueryGroup.MONTH -> key.split("-").let { (y, m) -> MONTH_NAMES[m.toInt() - 1] + " " + y }
        QueryGroup.WEEK -> "week of " + text.date(LocalDate.parse(key))
        QueryGroup.WEEKDAY -> DayOfWeek.entries[key.toInt()].name.lowercase().replaceFirstChar { it.uppercaseChar() }
        else -> key
    }

    private fun JsonObjectBuilder.rowsOut(q: Query, rows: List<Row>) {
        val singles = if (q.kind == null &&
            q.direction == QueryDirection.OUT
        ) {
            rows.filter { it.amount.minor > 0 }
        } else {
            rows
        }
        val ordered = when (q.sort) {
            QuerySort.SMALLEST -> singles.sortedWith(compareBy<Row> { it.amount.minor }.thenByDescending { it.date })
            QuerySort.LATEST -> singles.sortedByDescending { it.date }
            else -> singles.sortedWith(compareByDescending<Row> { it.amount.minor }.thenByDescending { it.date })
        }
        putJsonArray("rows") {
            ordered.take(q.limit ?: DEFAULT_ROWS).forEach { row ->
                addJsonObject {
                    put("date", text.date(row.date))
                    put("payee", text.payee(row.txn) ?: UNKNOWN)
                    put("amount", text.money(row.amount))
                    put("category", engine.categoryOf(row.txn))
                }
            }
        }
    }

    private fun JsonObjectBuilder.baseline(q: Query, vs: QueryVs, range: DateRange) {
        when (vs) {
            QueryVs.USUAL -> {
                // The three full months before this one, as a month's average.
                val firstOfMonth = LocalDate(ledger.today.year, ledger.today.month, 1)
                val before =
                    DateRange(
                        firstOfMonth.minus(USUAL_MONTHS, DateTimeUnit.MONTH),
                        firstOfMonth.minus(1, DateTimeUnit.DAY),
                    )
                // As much time as this period at the usual daily rate: 25 days of a month against 25
                // usual days, not against a whole month (#243 QA-01).
                val usualTotal = rows(q, before).sumOf(home) { it.amount }
                val usual = divide(usualTotal, before.days.toDouble() / range.days)
                val now = rows(q, range).sumOf(home) { it.amount }
                put("usual", text.money(usual))
                put("usual_days", range.days)
                put("usual_from", text.period(before))
                put("usual_is", "what ${range.days} days cost at your ${text.period(before)} rate")
                text.percent(now - usual, usual)?.let { pct ->
                    put("vs_usual", if (pct < 0) "${-pct}% less" else "$pct% more")
                }
            }

            QueryVs.PREVIOUS -> {
                val previous =
                    DateRange(range.start.minus(range.days, DateTimeUnit.DAY), range.start.minus(1, DateTimeUnit.DAY))
                put("previous_total", text.money(rows(q, previous).sumOf(home) { it.amount }))
                put("previous_period", text.period(previous))
            }
        }
    }

    // --- Helpers. ---

    private fun label(q: Query): String = when {
        q.direction == QueryDirection.BOTH && q.kind == null -> "money in, spent and net"
        q.metric == QueryMetric.AVG -> "average " + (q.per?.label ?: "per transaction")
        q.metric == QueryMetric.SUM -> "total"
        q.metric == QueryMetric.SHARE -> "share of all spending"
        else -> q.metric.wire
    }

    private fun divide(total: Money, by: Double): Money =
        if (by <= 0.0) total else Money((total.minor / by).roundToLong(), total.currency)

    private fun weekend(date: LocalDate) = date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY

    private fun monday(date: LocalDate): LocalDate = date.minus(date.dayOfWeek.ordinal, DateTimeUnit.DAY)

    private inline fun <T> List<T>.sumOf(currency: Currency, amount: (T) -> Money): Money =
        fold(Money.zero(currency)) { acc, item -> acc + amount(item) }

    /** A call's arguments, read once. */
    private data class Query(
        val direction: QueryDirection,
        val metric: QueryMetric,
        val per: QueryPer?,
        val groupBy: QueryGroup?,
        val include: ToolFilter?,
        val exclude: ToolFilter?,
        val min: Money?,
        val max: Money?,
        val kind: QueryKind?,
        val sort: QuerySort?,
        val limit: Int?,
        val vs: QueryVs?,
    ) {
        fun inAmount(amount: Money): Boolean {
            val size = if (amount.isNegative) -amount else amount
            return (min == null || size >= min) && (max == null || size <= max)
        }

        companion object {
            fun of(call: ValidCall, currency: Currency): Query = Query(
                direction = QueryDirection.fromWire(call.stringOrNull("direction")) ?: QueryDirection.OUT,
                metric = QueryMetric.fromWire(call.stringOrNull("metric")) ?: QueryMetric.SUM,
                per = QueryPer.fromWire(call.stringOrNull("per")),
                groupBy = QueryGroup.fromWire(call.stringOrNull("group_by")),
                include = call.filter(),
                exclude = call.filter("exclude"),
                min = call.long("amount_min")?.let { Money.ofMajor(it, currency) },
                max = call.long("amount_max")?.let { Money.ofMajor(it, currency) },
                kind = QueryKind.fromWire(call.stringOrNull("kind")),
                sort = QuerySort.fromWire(call.stringOrNull("sort")),
                limit = call.long("limit")?.toInt(),
                vs = QueryVs.fromWire(call.stringOrNull("vs")),
            )
        }
    }

    private companion object {
        val EARNED = setOf(TxnKind.INCOME, TxnKind.INTEREST)
        val TIME_GROUPS = setOf(QueryGroup.MONTH, QueryGroup.WEEK, QueryGroup.WEEKDAY)
        val MONTH_NAMES = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
        const val UNKNOWN = "unknown"
        const val OTHER = "other"
        const val MAX_GROUPS = 12
        const val DEFAULT_ROWS = 5
        const val USUAL_MONTHS = 3
        const val FULL_PERCENT = 100L
    }
}
