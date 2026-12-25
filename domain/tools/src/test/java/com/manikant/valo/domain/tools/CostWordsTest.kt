package com.manikant.valo.domain.tools

import com.manikant.valo.domain.engines.CostType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CostWordsTest {

    @Test
    fun `a question names one cost type, in English or Hinglish`() {
        assertEquals(
            CostType.FX_MARKUP,
            CostWords.named("How much have foreign currency markup fees cost me this year?"),
        )
        assertEquals(CostType.FX_MARKUP, CostWords.named("Forex charges kitne lage?"))
        assertEquals(CostType.LATE_FEE, CostWords.named("Did I pay any late fees?"))
        assertEquals(CostType.INTEREST, CostWords.named("Card pe kitna byaj laga?"))
    }

    @Test
    fun `no type, or several, names none`() {
        assertNull(CostWords.named("Is saal bank ne kitne charges kaate?"))
        assertNull(CostWords.named("What did interest and late fees cost me?"))
    }
}
