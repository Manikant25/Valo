package com.manikant.valo.core.common.money

import com.manikant.valo.core.common.money.Currency.Companion.INR
import io.kotest.property.Arb
import io.kotest.property.arbitrary.bind
import io.kotest.property.arbitrary.enum
import io.kotest.property.arbitrary.filter
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.long
import io.kotest.property.arbitrary.map
import io.kotest.property.arbitrary.of
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

/**
 * Properties checked on random amounts in both numbering styles and several currencies, including
 * the edge cases kotest always tries (0, ±1, Long.MIN_VALUE, Long.MAX_VALUE). A failure prints the
 * seed and a shrunk counter-example. Expected values are computed with BigInteger, independently
 * of the code under test.
 */
class MoneyPropertyTest {

    private val currencies = Arb.of(INR, TestCurrencies.USD, TestCurrencies.JPY)
    private val styles = Arb.enum<NumberingStyle>()
    private val anyAmount = Arb.bind(Arb.long(), currencies) { minor, currency -> Money(minor, currency) }

    /** Up to ±₹1,000 crore per amount: realistic, and a list of them can't overflow a Long. */
    private val ledgerAmount = Arb.long(-MAX_LEDGER_PAISE..MAX_LEDGER_PAISE).map { Money(it, INR) }

    private fun format(
        amount: Money,
        style: NumberingStyle,
        kind: AmountKind = AmountKind.Neutral,
        compact: Boolean = false,
    ) = MoneyFormat.format(amount, style, kind, compact)

    @Test
    fun fullFormatIsExactAndReadsBack() = runBlocking<Unit> {
        checkAll(ITERATIONS, anyAmount, styles) { amount, style ->
            assertEquals(BigInteger.valueOf(amount.minor), parse(format(amount, style), amount.currency))
        }
    }

    @Test
    fun fullFormatGroupsByStyleAndShowsMinorUnitsOnlyWhenNonZero() = runBlocking<Unit> {
        checkAll(ITERATIONS, anyAmount, styles) { amount, style ->
            val text = format(amount, style)
            assertTrue(text, fullPattern(amount.currency, style).matches(text))
            assertEquals(text, amount.minor % amount.currency.minorPerMajor != 0L, text.contains('.'))
        }
    }

    @Test
    fun kindDecidesTheSignWhateverTheStoredSign() = runBlocking<Unit> {
        checkAll(ITERATIONS, anyAmount, styles, Arb.enum<AmountKind>()) { amount, style, kind ->
            val text = format(amount, style, kind)
            val unsigned = format(amount, style).removePrefix(MoneyFormat.MINUS)
            val expected = when {
                kind == AmountKind.Transfer -> "${MoneyFormat.TRANSFER} $unsigned"
                amount.isZero -> unsigned
                kind == AmountKind.Debit -> MoneyFormat.MINUS + unsigned
                kind == AmountKind.Credit -> MoneyFormat.PLUS + unsigned
                amount.isNegative -> MoneyFormat.MINUS + unsigned
                else -> unsigned
            }
            assertEquals(expected, text)
        }
    }

    @Test
    fun compactIsWithinHalfADisplayedStepInTheRightUnit() = runBlocking<Unit> {
        checkAll(ITERATIONS, anyAmount, styles) { amount, style ->
            val text = format(amount, style, compact = true)
            val magnitude = BigInteger.valueOf(amount.minor).abs()
            val scales = style.compactScales
            val perMajor = BigInteger.valueOf(amount.currency.minorPerMajor)
            if (magnitude < scales.first().size.big() * perMajor) {
                assertEquals(format(amount, style), text)
                return@checkAll
            }
            val index = scales.indexOfFirst { text.endsWith(it.compactSuffix.orEmpty()) }
            assertTrue("$text has no compact suffix", index >= 0)
            val unit = scales[index].size.big() * perMajor
            val shown = parseCompact(text, amount.currency, unit)
            assertTrue("$text is too far from $magnitude", (shown - magnitude).abs() <= unit / BigInteger.valueOf(20))
            scales.getOrNull(index + 1)?.let { next ->
                assertTrue("$text should use ${next.compactSuffix}", shown < next.size.big() * perMajor)
            }
        }
    }

    @Test
    fun compactNeverReordersAmounts() = runBlocking<Unit> {
        checkAll(ITERATIONS, Arb.long(0..Long.MAX_VALUE), Arb.long(0..Long.MAX_VALUE), styles) { a, b, style ->
            val (low, high) = if (a <= b) Money(a, INR) to Money(b, INR) else Money(b, INR) to Money(a, INR)
            assertTrue(
                "${format(low, style, compact = true)} > ${format(high, style, compact = true)}",
                compactValue(low, style) <= compactValue(high, style),
            )
        }
    }

    @Test
    fun sumsAreExactAndOrderIndependent() = runBlocking<Unit> {
        checkAll(ITERATIONS, Arb.list(ledgerAmount, 0..200), styles) { amounts, style ->
            val expected = amounts.fold(BigInteger.ZERO) { total, amount -> total + BigInteger.valueOf(amount.minor) }
            val total = amounts.sum(INR)

            assertEquals(expected, BigInteger.valueOf(total.minor))
            assertEquals(total, amounts.shuffled().sum(INR))
            assertEquals(expected, parse(format(total, style), INR))
        }
    }

    @Test
    fun splittingALedgerDoesNotChangeItsTotal() = runBlocking<Unit> {
        checkAll(ITERATIONS, Arb.list(ledgerAmount, 0..100), Arb.list(ledgerAmount, 0..100)) { first, second ->
            assertEquals((first + second).sum(INR), first.sum(INR) + second.sum(INR))
        }
    }

    @Test
    fun mixedCurrenciesAreAlwaysRejected() = runBlocking<Unit> {
        val pairs = Arb.bind(anyAmount, anyAmount) { a, b -> a to b }.filter { (a, b) -> a.currency != b.currency }
        checkAll(ITERATIONS, pairs) { (a, b) ->
            assertThrows(IllegalArgumentException::class.java) { a + b }
            assertThrows(IllegalArgumentException::class.java) { a - b }
            assertThrows(IllegalArgumentException::class.java) { a.compareTo(b) }
            assertThrows(IllegalArgumentException::class.java) { listOf(a, b).sum(a.currency) }
        }
    }

    @Test
    fun spokenWordsReadBackToTheAmount() = runBlocking<Unit> {
        checkAll(ITERATIONS, anyAmount, styles) { amount, style ->
            val spoken = AmountWords.spoken(amount, style)
            assertTrue(spoken, spoken.split(' ').all { it in vocabulary(amount.currency, style) })
            assertEquals(spoken, BigInteger.valueOf(amount.minor).abs(), parseSpoken(spoken, amount.currency, style))
        }
    }

    private fun compactValue(amount: Money, style: NumberingStyle): BigInteger {
        val text = format(amount, style, compact = true)
        val perMajor = BigInteger.valueOf(amount.currency.minorPerMajor)
        val scale = style.compactScales.lastOrNull { text.endsWith(it.compactSuffix.orEmpty()) }
        return if (scale ==
            null
        ) {
            parse(text, amount.currency)
        } else {
            parseCompact(text, amount.currency, scale.size.big() * perMajor)
        }
    }

    private companion object {
        const val ITERATIONS = 2_000
        const val MAX_LEDGER_PAISE = 1_000L * 10_000_000L * 100L

        val ONES = listOf(
            "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven",
            "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
        )
        val TENS = listOf("twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")

        fun ULong.big(): BigInteger = BigInteger(toString())

        fun fullPattern(currency: Currency, style: NumberingStyle): Regex {
            val grouping = when (style) {
                NumberingStyle.Indian -> """(\d{1,3}|\d{1,2}(,\d{2})*,\d{3})"""
                NumberingStyle.International -> """\d{1,3}(,\d{3})*"""
            }
            val minor = if (currency.minorDigits == 0) "" else """(\.\d{${currency.minorDigits}})?"""
            return Regex("^${MoneyFormat.MINUS}?${Regex.escape(currency.symbol)}$grouping$minor$")
        }

        fun unitWords(currency: Currency): Set<String> = listOfNotNull(currency.majorUnit, currency.minorUnit)
            .flatMap { listOf(it.singular, it.plural) }
            .toSet()

        fun vocabulary(currency: Currency, style: NumberingStyle): Set<String> =
            (ONES + TENS + "hundred" + "and" + style.scales.map { it.word } + unitWords(currency)).toSet()

        /** "−₹1,23,456.78" → -12345678 minor units. */
        fun parse(text: String, currency: Currency): BigInteger {
            val negative = text.startsWith(MoneyFormat.MINUS)
            val digits = text.substringAfter(currency.symbol).replace(",", "")
            val major = BigInteger(digits.substringBefore('.'))
            val minor = BigInteger(digits.substringAfter('.', "0"))
            val total = major * BigInteger.valueOf(currency.minorPerMajor) + minor
            return if (negative) total.negate() else total
        }

        /** "₹1,234.5Cr" → minor units, where [unit] is one L, Cr, K, M or B in minor units. */
        fun parseCompact(text: String, currency: Currency, unit: BigInteger): BigInteger {
            val number = text.substringAfter(currency.symbol).trimEnd { it.isLetter() }.replace(",", "")
            val whole = BigInteger(number.substringBefore('.'))
            val tenths = BigInteger(number.substringAfter('.', "0"))
            return whole * unit + tenths * unit / BigInteger.TEN
        }

        /** Splits on "and", tells the parts apart by their unit word, and reads each number back. */
        fun parseSpoken(spoken: String, currency: Currency, style: NumberingStyle): BigInteger {
            val minorNames = currency.minorUnit?.let { setOf(it.singular, it.plural) }.orEmpty()
            var major = BigInteger.ZERO
            var minor = BigInteger.ZERO
            for (part in spoken.split(" and ")) {
                val words = part.split(' ')
                val number = words.filterNot { it in unitWords(currency) }.joinToString(" ")
                if (words.last() in
                    minorNames
                ) {
                    minor = parseNumber(number, style)
                } else {
                    major = parseNumber(number, style)
                }
            }
            return major * BigInteger.valueOf(currency.minorPerMajor) + minor
        }

        /**
         * A scale word multiplies what was said since the last larger scale; the style's top scale
         * multiplies everything before it, so nested amounts ("one lakh crore") read back correctly.
         */
        fun parseNumber(words: String, style: NumberingStyle): BigInteger {
            val top = style.scales.last()
            var total = BigInteger.ZERO
            var current = BigInteger.ZERO
            for (word in words.split(' ')) {
                val scale = style.scales.firstOrNull { it.word == word }
                when {
                    word == "hundred" -> current *= BigInteger.valueOf(100)

                    scale === top -> {
                        total = (total + current) * top.size.big()
                        current = BigInteger.ZERO
                    }

                    scale != null -> {
                        total += current * scale.size.big()
                        current = BigInteger.ZERO
                    }

                    word in TENS -> current += BigInteger.valueOf(20L + 10L * TENS.indexOf(word))

                    else -> current += BigInteger.valueOf(ONES.indexOf(word).toLong().also { check(it >= 0) { word } })
                }
            }
            return total + current
        }
    }
}
