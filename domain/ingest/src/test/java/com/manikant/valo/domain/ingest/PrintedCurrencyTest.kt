package com.manikant.valo.domain.ingest

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ingest.TestMessages.notification
import com.manikant.valo.domain.ingest.learned.LearnedTemplates
import com.manikant.valo.domain.ingest.llm.LlmExtraction
import com.manikant.valo.domain.ingest.review.ReviewReason
import com.manikant.valo.domain.regions.ActiveRegions
import com.manikant.valo.domain.regions.ClassifierRules
import com.manikant.valo.domain.regions.DateOrder
import com.manikant.valo.domain.regions.MerchantRules
import com.manikant.valo.domain.regions.RailRules
import com.manikant.valo.domain.regions.RegionDefaults
import com.manikant.valo.domain.regions.RegionPack
import com.manikant.valo.domain.regions.ScamHelp
import com.manikant.valo.domain.regions.SenderScheme
import com.manikant.valo.domain.regions.StatementRules
import com.manikant.valo.domain.regions.formats.Channel
import com.manikant.valo.domain.regions.formats.MessageFormat
import com.manikant.valo.domain.regions.formats.Shape
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * QA-08: an amount keeps the currency its message prints, whoever reads it (the model, a pack's
 * template, a learned template), and one printed without a currency is in the user's home
 * currency, never a fixed one. Fictional merchants and made-up amounts.
 */
class PrintedCurrencyTest {

    private fun config(home: Currency, regions: ActiveRegions = ActiveRegions.NONE) =
        IngestConfig(regions = regions, homeCurrency = home, zone = INDIA_ZONE)

    private fun answer(amount: String, balance: String? = null, merchant: String = "Corner Cafe") = LlmExtraction(
        isTxn = true,
        kind = TxnKind.PURCHASE,
        amount = amount,
        direction = Direction.DEBIT,
        accountLast4 = "4821",
        merchant = merchant,
        refNo = null,
        balance = balance,
        date = null,
    )

    /** [message] through a deferred pipeline and the model's [answer], as the app's background model work runs it. */
    private fun modelRead(config: IngestConfig, message: RawMessage, answer: LlmExtraction): IngestResult =
        runBlocking {
            val pipeline = IngestPipeline(config, deferModel = true)
            pipeline.process(message)
            pipeline.applyModelAnswer(message.id, answer)!!
        }

    private fun accepted(result: IngestResult) = (result as IngestResult.Accepted).captured.extraction

    private fun money(major: Long, minor: Long, currency: Currency) =
        Money(major * currency.minorPerMajor + minor, currency)

    @Test
    fun `the model's dollar, pound and euro alerts keep their currency on a rupee phone`() {
        val home = config(Currency.INR)
        val dollars = notification("You spent $42.10 at Corner Cafe with card ending 4821")
        assertEquals(money(42, 10, Currency.USD), accepted(modelRead(home, dollars, answer("42.10"))).amount)

        val pounds = notification("You spent £18.25 at Kestrel Books with card ending 4821")
        assertEquals(
            money(18, 25, Currency.GBP),
            accepted(modelRead(home, pounds, answer("18.25", merchant = "Kestrel Books"))).amount,
        )

        val euros = notification("You spent EUR 12.40 at Harbour Deli with card ending 4821")
        assertEquals(
            money(12, 40, Currency.EUR),
            accepted(modelRead(home, euros, answer("12.40", merchant = "Harbour Deli"))).amount,
        )
    }

    @Test
    fun `the QA-08 example is dollars, not rupees`() {
        val message = notification("You spent $42.10 at Corner Cafe with card ending 4821. Available balance $1,250.00")
        val read = accepted(modelRead(config(Currency.INR), message, answer("42.10", balance = "1,250.00")))
        assertEquals(money(42, 10, Currency.USD), read.amount)
        assertEquals(money(1250, 0, Currency.USD), read.balance)
        assertEquals(ParsedBy.LLM, read.parsedBy)
    }

    @Test
    fun `a marker the model copies with the amount counts too`() {
        val message = notification("You spent $42.10 at Corner Cafe with card ending 4821")
        val cad = Currency.of("CAD")
        assertEquals(money(42, 10, cad), accepted(modelRead(config(cad), message, answer("$42.10"))).amount)
    }

    @Test
    fun `an amount printed without a currency is in the home currency`() {
        val message = notification("You spent 23.75 at Corner Cafe with card ending 4821")
        assertEquals(
            money(23, 75, Currency.EUR),
            accepted(modelRead(config(Currency.EUR), message, answer("23.75"))).amount,
        )
        assertEquals(
            money(23, 75, Currency.GBP),
            accepted(modelRead(config(Currency.GBP), message, answer("23.75"))).amount,
        )
    }

    @Test
    fun `an unmarked balance is in the home currency, as a template reads one`() {
        val message = notification("You spent USD 42.10 at Corner Cafe with card ending 4821. Avl limit 50,000.00")
        val read = accepted(modelRead(config(Currency.INR), message, answer("42.10", balance = "50,000.00")))
        assertEquals(money(42, 10, Currency.USD), read.amount)
        assertEquals(money(50_000, 0, Currency.INR), read.balance)
    }

    @Test
    fun `an ambiguous dollar is the user's own dollar, else the US dollar`() {
        val message = notification("You spent $42.10 at Corner Cafe with card ending 4821")
        val cad = Currency.of("CAD")
        assertEquals(money(42, 10, cad), accepted(modelRead(config(cad), message, answer("42.10"))).amount)
        assertEquals(
            money(42, 10, Currency.USD),
            accepted(modelRead(config(Currency.EUR), message, answer("42.10"))).amount,
        )
        // The region's dollar settles it when the home currency doesn't.
        val canada = ActiveRegions(listOf(testPack("ca", "CAD")))
        assertEquals(
            money(42, 10, cad),
            accepted(modelRead(config(Currency.EUR, canada), message, answer("42.10"))).amount,
        )
    }

    @Test
    fun `kronor none of the user's currencies settle go to the user`() {
        val message = notification("You spent 250.00 kr at Zenora Market with card ending 4821")
        val review = modelRead(config(Currency.EUR), message, answer("250.00", merchant = "Zenora Market"))
        assertEquals(setOf(ReviewReason.UNREADABLE_EXTRACTION), (review as IngestResult.NeedsReview).item.reasons)

        val sek = Currency.of("SEK")
        assertEquals(
            money(250, 0, sek),
            accepted(modelRead(config(sek), message, answer("250.00", merchant = "Zenora Market"))).amount,
        )
    }

    @Test
    fun `a pack's template reads in the pack's currency, whatever the home currency`() = runBlocking {
        val pack = testPack(
            "gb",
            "GBP",
            MessageFormat(
                "test_card_payment",
                Channel.APP,
                Shape.Transaction(Direction.DEBIT) { TxnKind.PURCHASE },
                """You spent £(?<amount>[\d,]+\.\d{2}) at (?<merchant>.+?) with card ending (?<account>\d{4})""",
            ),
        )
        val pipeline = IngestPipeline(config(Currency.EUR, ActiveRegions(listOf(pack))))
        val result = pipeline.process(notification("You spent £18.25 at Kestrel Books with card ending 4821"))
        val read = accepted(result)
        assertEquals(ParsedBy.TEMPLATE, read.parsedBy)
        assertEquals(money(18, 25, Currency.GBP), read.amount)
    }

    @Test
    fun `a learned template keeps the currency its message prints`() {
        val templates = LearnedTemplates(currencies = config(Currency.INR).currencies)
        val first = notification("You spent $42.10 at Corner Cafe with card ending 4821", time = "09:00:00")
        val verified = TestMessages.extraction(
            first,
            money(42, 10, Currency.USD),
            accountLast4 = "4821",
            merchant = "Corner Cafe",
            parsedBy = ParsedBy.LLM,
        )
        assertNotNull(templates.learn(first, verified, TestMessages.DAY))

        val second = notification("You spent $7.95 at Corner Cafe with card ending 4821", time = "10:00:00")
        val read = templates.parse(second, TestMessages.DAY)!!.extraction
        assertEquals(ParsedBy.LEARNED_TEMPLATE, read.parsedBy)
        assertEquals(money(7, 95, Currency.USD), read.amount)
    }

    private fun testPack(id: String, currency: String, vararg formats: MessageFormat) = object : RegionPack {
        override val id = id
        override val countries = setOf(id.uppercase())
        override val defaults = RegionDefaults(currency, DateOrder.DAY_MONTH_YEAR, listOf("en"))
        override val senders = SenderScheme { null }
        override val formats = formats.toList()
        override val classifier = ClassifierRules(amount = Regex("""£\s?[\d,]+\.\d{2}"""))
        override val rails = RailRules()
        override val banks = emptyMap<String, String>()
        override val merchants = MerchantRules()
        override val statements = StatementRules()
        override val safety = ScamHelp.GENERIC
        override val notificationApps = setOf("app.test.$id")
    }
}
