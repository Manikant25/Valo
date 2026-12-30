package com.manikant.valo.core.data.receipt

import org.junit.Assert.assertEquals
import org.junit.Test

class ReceiptRowsTest {

    private fun line(text: String, left: Int, top: Int, height: Int = 40) = TextBox(text, left, top, top + height)

    @Test
    fun `a label and its amount far apart make one row`() {
        val rows = receiptRows(
            listOf(
                line("450.00", left = 600, top = 802),
                line("TOTAL", left = 40, top = 800),
                line("Kestrel Mart", left = 200, top = 100),
            ),
        )
        assertEquals(listOf("Kestrel Mart", "TOTAL 450.00"), rows)
    }

    @Test
    fun `rows go top to bottom even when the reader returns them out of order`() {
        val rows = receiptRows(
            listOf(
                line("Thank you", left = 100, top = 1200),
                line("Tea 2 x 20.00", left = 40, top = 500),
                line("Bread 45.00", left = 40, top = 450),
            ),
        )
        assertEquals(listOf("Bread 45.00", "Tea 2 x 20.00", "Thank you"), rows)
    }

    @Test
    fun `a slightly tilted photo still pairs a label with its amount`() {
        val rows = receiptRows(listOf(line("SUBTOTAL", left = 40, top = 300), line("400.00", left = 620, top = 318)))
        assertEquals(listOf("SUBTOTAL 400.00"), rows)
    }

    @Test
    fun `blank lines are dropped`() {
        assertEquals(emptyList<String>(), receiptRows(listOf(line("  ", left = 0, top = 0))))
    }
}
