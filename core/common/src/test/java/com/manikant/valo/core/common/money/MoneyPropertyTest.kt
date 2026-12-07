package com.manikant.valo.core.common.money

import com.manikant.valo.core.common.money.Currency.Companion.INR
import com.manikant.valo.core.common.money.IndianMoneyFormat.format
import io.kotest.property.Arb
import io.kotest.property.arbitrary.enum
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.long
import io.kotest.property.arbitrary.map
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

/**
 * Properties checked on random amounts, including the edge cases kotest always tries (0, ±1,
 * Long.MIN_VALUE, Long.MAX_VALUE). A failure prints the seed and a shrunk counter-example.
 * Expected values are computed with BigInteger, independently of the code under test.
 */
class MoneyPropertyTest {

    private val anyAmount = Arb.long().map { Money(it, INR) }

    /** Up to ±₹1,000 crore per amount: realistic, and a list of them can't overflow a Long. */
    private val ledgerAmount = Arb.long(-MAX_LEDGER_PAISE..MAX_LEDGER_PAISE).map { Money(it, INR) }

    @Test
    fun fullFormatIsExactAndReadsBack() = runBlocking<Unit> {
        checkAll(ITERATIONS, anyAmount) { amount ->
            assertEquals(BigInteger.valueOf(amount.minor), parse(format(amount)))
        }
    }

    @Test
    fun fullFormatUsesIndianGroupingAndPaiseOnlyWhenNonZero() = runBlocking<Unit> {
        checkAll(ITERATIONS, anyAmount) { amount ->
            val text = format(amount)
            assertTrue(text, FULL_PATTERN.matches(text))
            assertEquals(text, amount.minor % 100 != 0L, text.contains('.'))
        }
    }

    @Test
    fun kindDecidesTheSignWhateverTheStoredSign() = runBlocking<Unit> {
        checkAll(ITERATIONS, anyAmount, Arb.enum<AmountKind>()) { amount, kind ->
            val text = format(amount, kind)
            val unsigned = format(amount).removePrefix(IndianMoneyFormat.MINUS)
            val expected = when {
                kind == AmountKind.Transfer -> "${IndianMoneyFormat.TRANSFER} $unsigned"
                amount.isZero -> unsigned
                kind == AmountKind.Debit -> IndianMoneyFormat.MINUS + unsigned
                kind == AmountKind.Credit -> IndianMoneyFormat.PLUS + unsigned
                amount.isNegative -> IndianMoneyFormat.MINUS + unsigned
                else -> unsigned
            }
            assertEquals(expected, text)
        }
    }

    @Test
    fun compactIsWithinHalfADisplayedStep() = runBlocking<Unit> {
        checkAll(ITERATIONS, anyAmount) { amount ->
            val text = format(amount, compact = true)
            val magnitude = BigInteger.valueOf(amount.minor).abs()
            when {
                magnitude < LAKH -> assertEquals(format(amount), text)

                text.endsWith("Cr") -> assertWithinHalfStep(text, magnitude, CRORE)

                else -> {
                    assertTrue(text, text.endsWith("L"))
                    assertWithinHalfStep(text, magnitude, LAKH)
                    assertTrue("$text should be shown in crore", parseCompact(text, LAKH) < CRORE)
                }
            }
        }
    }

    @Test
    fun compactNeverReordersAmounts() = runBlocking<Unit> {
        checkAll(ITERATIONS, Arb.long(0..Long.MAX_VALUE), Arb.long(0..Long.MAX_VALUE)) { a, b ->
            val (low, high) = if (a <= b) a to b else b to a
            assertTrue(
                "$low → ${format(
                    Money(low, INR),
                    compact = true,
                )}, $high → ${format(Money(high, INR), compact = true)}",
                compactValue(Money(low, INR)) <= compactValue(Money(high, INR)),
            )
        }
    }

    @Test
    fun sumsAreExactAndOrderIndependent() = runBlocking<Unit> {
        checkAll(ITERATIONS, Arb.list(ledgerAmount, 0..200)) { amounts ->
            val expected = amounts.fold(BigInteger.ZERO) { total, amount -> total + BigInteger.valueOf(amount.minor) }
            val total = amounts.sum(INR)

            assertEquals(expected, BigInteger.valueOf(total.minor))
            assertEquals(total, amounts.shuffled().sum(INR))
            assertEquals(expected, parse(format(total)))
        }
    }

    @Test
    fun splittingALedgerDoesNotChangeItsTotal() = runBlocking<Unit> {
        checkAll(ITERATIONS, Arb.list(ledgerAmount, 0..100), Arb.list(ledgerAmount, 0..100)) { first, second ->
            assertEquals((first + second).sum(INR), first.sum(INR) + second.sum(INR))
        }
    }

    @Test
    fun spokenWordsReadBackToTheAmount() = runBlocking<Unit> {
        checkAll(ITERATIONS, anyAmount) { amount ->
            val spoken = IndianAmountWords.spoken(amount)
            assertTrue(spoken, spoken.split(' ').all { it in VOCABULARY })
            assertEquals(spoken, BigInteger.valueOf(amount.minor).abs(), parseSpoken(spoken))
        }
    }

    private fun assertWithinHalfStep(text: String, magnitude: BigInteger, unit: BigInteger) {
        val shown = parseCompact(text, unit)
        val halfStep = unit / BigInteger.valueOf(20)
        assertTrue("$text is too far from $magnitude paise", (shown - magnitude).abs() <= halfStep)
    }

    private fun compactValue(amount: Money): BigInteger {
        val text = format(amount, compact = true)
        return when {
            text.endsWith("Cr") -> parseCompact(text, CRORE)
            text.endsWith("L") -> parseCompact(text, LAKH)
            else -> parse(text)
        }
    }

    private companion object {
        const val ITERATIONS = 2_000
        const val MAX_LEDGER_PAISE = 1_000L * 10_000_000L * 100L

        val LAKH: BigInteger = BigInteger.valueOf(100_000L * 100L)
        val CRORE: BigInteger = BigInteger.valueOf(10_000_000L * 100L)

        val FULL_PATTERN = Regex("""^−?₹(\d{1,3}|\d{1,2}(,\d{2})*,\d{3})(\.\d{2})?$""")

        val ONES = listOf(
            "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven",
            "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
        )
        val TENS = listOf("twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
        val VOCABULARY = ONES + TENS + listOf("hundred", "thousand", "lakh", "crore", "rupees", "and", "paise", "paisa")

        /** "−₹1,23,456.78" → -12345678 paise. */
        fun parse(text: String): BigInteger {
            val negative = text.startsWith(IndianMoneyFormat.MINUS)
            val digits = text.substringAfter(INR.symbol).replace(",", "")
            val rupees = BigInteger(digits.substringBefore('.'))
            val paise = BigInteger(digits.substringAfter('.', "0"))
            val total = rupees * BigInteger.valueOf(100) + paise
            return if (negative) total.negate() else total
        }

        /** "₹1,234.5Cr" → paise, using [unit] for one L or Cr. */
        fun parseCompact(text: String, unit: BigInteger): BigInteger {
            val number = text.substringAfter(INR.symbol).removeSuffix("Cr").removeSuffix("L")
                .replace(",", "")
            val whole = BigInteger(number.substringBefore('.'))
            val tenths = BigInteger(number.substringAfter('.', "0"))
            return whole * unit + tenths * unit / BigInteger.TEN
        }

        /**
         * Reads Indian number words back into paise. A scale word multiplies everything said since
         * the last larger scale, so nested crores ("one lakh crore") read back correctly.
         */
        fun parseSpoken(spoken: String): BigInteger {
            val rupeeWords = if (spoken.startsWith("rupees ")) {
                spoken.removePrefix("rupees ").substringBefore(" and ")
            } else {
                ""
            }
            val paiseWords = when {
                spoken.contains(" and ") -> spoken.substringAfter(" and ")
                rupeeWords.isEmpty() -> spoken
                else -> ""
            }.removeSuffix(" paise").removeSuffix(" paisa")
            val rupees = if (rupeeWords.isEmpty()) BigInteger.ZERO else parseNumber(rupeeWords)
            val paise = if (paiseWords.isEmpty()) BigInteger.ZERO else parseNumber(paiseWords)
            return rupees * BigInteger.valueOf(100) + paise
        }

        fun parseNumber(words: String): BigInteger {
            var total = BigInteger.ZERO
            var current = BigInteger.ZERO
            for (word in words.split(' ')) {
                when (word) {
                    "hundred" -> current *= BigInteger.valueOf(100)

                    "thousand" -> {
                        total += current * BigInteger.valueOf(1_000)
                        current = BigInteger.ZERO
                    }

                    "lakh" -> {
                        total += current * BigInteger.valueOf(100_000)
                        current = BigInteger.ZERO
                    }

                    "crore" -> {
                        total = (total + current) * BigInteger.valueOf(10_000_000)
                        current = BigInteger.ZERO
                    }

                    in TENS -> current += BigInteger.valueOf(20L + 10L * TENS.indexOf(word))

                    else -> current += BigInteger.valueOf(ONES.indexOf(word).toLong().also { check(it >= 0) { word } })
                }
            }
            return total + current
        }
    }
}
