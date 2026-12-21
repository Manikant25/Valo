package com.manikant.valo.core.data.assistant

import com.manikant.valo.core.data.INDIA
import com.manikant.valo.domain.regions.ActiveRegions
import com.manikant.valo.domain.tools.CoreTerms
import com.manikant.valo.domain.tools.TermResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PackTermSourceTest {

    private val india = TermResolver(PackTermSource.terms(INDIA))

    @Test
    fun `no pack gives the core terms`() {
        assertEquals(CoreTerms.ALL, PackTermSource.terms(ActiveRegions.NONE))
    }

    @Test
    fun `the India pack's words join the core concepts`() {
        val questions = mapOf(
            "Is mahine khane pe kitna gaya?" to "food",
            "Gaadi ka kharcha is saal kitna hua?" to "car",
            "इस महीने गाड़ी पर कितना खर्च हुआ?" to "car",
            "Bahar ka khana kitne ka hua?" to "eating_out",
            "Kiraya kitna diya?" to "rent",
        )
        questions.forEach { (question, concept) ->
            val terms = india.resolve(question) { true }.terms
            assertEquals(question, listOf(concept), terms.map { it.concept })
        }
    }

    @Test
    fun `car brings the pack's merchants, card ka bill is no utility bill, ke alawa leaves things out`() {
        val car = india.resolve("What did my car cost?") { true }.terms.single()
        assertEquals(listOf("fuel"), car.categories)
        assertTrue(car.merchants.contains("FASTag"))
        assertEquals(emptyList<String>(), india.resolve("Card ka bill kitna hai?") { true }.terms)
        assertTrue(india.resolve("Rent ke alawa kitna kharcha hua?") { true }.except)
    }
}
