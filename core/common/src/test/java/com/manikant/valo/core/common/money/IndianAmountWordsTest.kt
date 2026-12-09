package com.manikant.valo.core.common.money

import com.manikant.valo.core.common.money.IndianAmountWords.spoken
import org.junit.Assert.assertEquals
import org.junit.Test

class IndianAmountWordsTest {

    @Test
    fun readsRupeesInIndianNumbering() {
        assertEquals("rupees one thousand four hundred eighty", spoken(Paise.ofRupees(1_480)))
        assertEquals("rupees zero", spoken(Paise.Zero))
        assertEquals("rupees seventeen", spoken(Paise.ofRupees(17)))
        assertEquals("rupees forty five", spoken(Paise.ofRupees(45)))
        assertEquals("rupees one lakh fifty thousand", spoken(Paise.ofRupees(150_000)))
        assertEquals(
            "rupees two crore thirty lakh five thousand one hundred one",
            spoken(Paise.ofRupees(23_005_101)),
        )
    }

    @Test
    fun largeCroreCountsNest() {
        assertEquals("rupees one hundred twenty crore", spoken(Paise.ofRupees(1_200_000_000)))
        assertEquals("rupees one crore crore", spoken(Paise.ofRupees(100_000_000_000_000)))
    }

    @Test
    fun readsPaise() {
        assertEquals("rupees one thousand four hundred eighty and fifty paise", spoken(Paise(148_050)))
        assertEquals("fifty paise", spoken(Paise(50)))
        assertEquals("one paisa", spoken(Paise(1)))
        assertEquals("rupees one and one paisa", spoken(Paise(101)))
    }

    @Test
    fun ignoresTheSign() {
        assertEquals(spoken(Paise.ofRupees(450)), spoken(Paise.ofRupees(-450)))
    }
}
