package com.manikant.valo.core.common.money

import com.manikant.valo.core.common.money.Currency.Companion.INR
import com.manikant.valo.core.common.money.IndianAmountWords.spoken
import org.junit.Assert.assertEquals
import org.junit.Test

class IndianAmountWordsTest {

    @Test
    fun readsRupeesInIndianNumbering() {
        assertEquals("rupees one thousand four hundred eighty", spoken(Money.ofMajor(1_480, INR)))
        assertEquals("rupees zero", spoken(Money.zero(INR)))
        assertEquals("rupees seventeen", spoken(Money.ofMajor(17, INR)))
        assertEquals("rupees forty five", spoken(Money.ofMajor(45, INR)))
        assertEquals("rupees one lakh fifty thousand", spoken(Money.ofMajor(150_000, INR)))
        assertEquals(
            "rupees two crore thirty lakh five thousand one hundred one",
            spoken(Money.ofMajor(23_005_101, INR)),
        )
    }

    @Test
    fun largeCroreCountsNest() {
        assertEquals("rupees one hundred twenty crore", spoken(Money.ofMajor(1_200_000_000, INR)))
        assertEquals("rupees one crore crore", spoken(Money.ofMajor(100_000_000_000_000, INR)))
    }

    @Test
    fun readsPaise() {
        assertEquals("rupees one thousand four hundred eighty and fifty paise", spoken(Money(148_050, INR)))
        assertEquals("fifty paise", spoken(Money(50, INR)))
        assertEquals("one paisa", spoken(Money(1, INR)))
        assertEquals("rupees one and one paisa", spoken(Money(101, INR)))
    }

    @Test
    fun ignoresTheSign() {
        assertEquals(spoken(Money.ofMajor(450, INR)), spoken(Money.ofMajor(-450, INR)))
    }
}
