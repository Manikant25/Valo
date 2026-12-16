package com.manikant.valo.domain.ledger.merchant

import com.manikant.valo.domain.ledger.golden.INDIA
import com.manikant.valo.domain.ledger.golden.INDIA_ALIASES
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The India pack's seed dictionary, through the core's alias clean-up and lookup. */
class SeedMerchantsTest {

    private val entries = INDIA.merchantSeeds

    @Test
    fun `about 300 merchants and billers, each with a known category`() {
        assertTrue("only ${entries.size} entries", entries.size >= MIN_ENTRIES)
        assertEquals(entries.size, entries.map { it.id }.toSet().size)
        val unknown = entries.filter { it.categoryId !in Categories.ALL }
        assertTrue("unknown categories: $unknown", unknown.isEmpty())
    }

    @Test
    fun `no name or alias of one merchant cleans up to another merchant's key`() {
        val owners = entries.flatMap { entry ->
            (listOf(entry.displayName, entry.id) + entry.aliases).mapNotNull(INDIA_ALIASES::clean)
                .map { it.key to entry.id }
        }.distinct().groupBy({ it.first }, { it.second })
        val shared = owners.filterValues { it.size > 1 }
        assertTrue("keys shared by several merchants: $shared", shared.isEmpty())
    }

    @Test
    fun `every entry resolves to itself through the dictionary`() {
        val wrong = entries.filter { entry ->
            (listOf(entry.displayName) + entry.aliases).any { name ->
                MerchantDictionary.of(INDIA).lookup(INDIA_ALIASES.clean(name)!!)?.id != entry.id
            }
        }
        assertTrue("entries that resolve elsewhere: ${wrong.map { it.id }}", wrong.isEmpty())
    }

    private companion object {
        const val MIN_ENTRIES = 290
    }
}
