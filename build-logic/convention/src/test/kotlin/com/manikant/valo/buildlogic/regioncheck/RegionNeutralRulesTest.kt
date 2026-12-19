package com.manikant.valo.buildlogic.regioncheck

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RegionNeutralRulesTest {

    private val core = "domain/ingest/src/main/java/X.kt"

    private fun problems(source: String, path: String = core) = RegionNeutralRules.check(path, source)

    @Test
    fun indiaOnlyIdentifiersAndLiteralsFail() {
        assertEquals(1, problems("val neftRef = 1").size)
        assertEquals(1, problems("""val x = "Paid via UPI"""").size)
        assertEquals("one problem per word", 2, problems("""val x = Regex("(?:rs|inr)$")""").size)
        assertEquals(1, problems("""val banks = mapOf("HDFCBK" to "x")""").size)
        assertEquals(1, problems("""val amount = "₹500"""").size)
        assertEquals(1, problems("val paiseTotal = 0L").size)
        assertTrue(problems("""val x = "${'$'}{a} lakh"""").single().contains("lakh"))
    }

    @Test
    fun commentsAndGenericWordsPass() {
        assertTrue(problems("// UPI Lite, HDFC and NEFT are examples\n/* ₹ and lakh */\nval x = 1").isEmpty())
        assertTrue(problems("""val errs = listOf("pairs", "Kotlin", "chart axis", "upgrade")""").isEmpty())
    }

    @Test
    fun theAllowlistIsExplicitAndScoped() {
        assertTrue(problems("val c = Currency.INR").isEmpty())
        assertEquals(1, problems("val INR = 1").size)
        assertTrue(problems("""val zone = TimeZone.of("Asia/Kolkata")""").isEmpty())
        assertTrue(problems("val t = InstrumentType.UPI_LITE").isEmpty())
        val money = "core/common/src/main/java/com/manikant/valo/core/common/money/Currency.kt"
        assertTrue(problems("""val INR = Currency("INR", "₹", "paise")""", money).isEmpty())
        assertEquals(1, problems("""val x = "paise"""", "core/common/src/main/java/Other.kt").size)
    }

    @Test
    fun everyAllowanceSaysWhy() {
        RegionNeutralRules.ALLOWLIST.forEach { assertTrue(it.reason, it.reason.length > 20) }
        assertTrue("keep the allowlist small", RegionNeutralRules.ALLOWLIST.size <= MAX_ALLOWANCES)
    }

    private companion object {
        const val MAX_ALLOWANCES = 8
    }
}
