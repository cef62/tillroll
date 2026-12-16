package app.tillroll.shared.domain

import app.tillroll.shared.domain.Samples.budgetEur
import app.tillroll.shared.domain.Samples.budgetUsd
import app.tillroll.shared.domain.Samples.card
import app.tillroll.shared.domain.Samples.cash
import app.tillroll.shared.domain.Samples.foreign
import app.tillroll.shared.domain.Samples.groceries
import app.tillroll.shared.domain.Samples.invoice
import app.tillroll.shared.domain.Samples.oldCategory
import app.tillroll.shared.domain.Samples.policy
import app.tillroll.shared.domain.Samples.policyPdf
import app.tillroll.shared.domain.Samples.receiptPhoto
import app.tillroll.shared.domain.Samples.walletDraft
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

class ExportJsonTest {
    private val json = ExportFormat.json

    private fun <T> roundTrip(
        serializer: KSerializer<T>,
        value: T,
    ) {
        val text = json.encodeToString(serializer, value)
        assertEquals(value, json.decodeFromString(serializer, text), text)
        // Stable: a second pass writes the same bytes, so a re-export does not churn a synced folder.
        assertEquals(text, json.encodeToString(serializer, json.decodeFromString(serializer, text)))
    }

    @Test
    fun everyEntityRoundTrips() {
        for (e in listOf(walletDraft, foreign, policy)) roundTrip(Expense.serializer(), e)
        for (c in listOf(groceries, oldCategory)) roundTrip(Category.serializer(), c)
        for (a in listOf(card, cash)) roundTrip(Account.serializer(), a)
        for (a in listOf(receiptPhoto, invoice, policyPdf)) roundTrip(Attachment.serializer(), a)
        for (b in listOf(budgetEur, budgetUsd)) roundTrip(Budget.serializer(), b)
        roundTrip(ExpenseFile.serializer(), ExpenseFile(1, foreign, listOf(receiptPhoto, invoice)))
        roundTrip(ExpenseFile.serializer(), ExpenseFile(1, policy, listOf(policyPdf)))
        roundTrip(ExpenseFile.serializer(), ExpenseFile(1, walletDraft, emptyList()))
        roundTrip(CategoriesFile.serializer(), CategoriesFile(1, listOf(groceries, oldCategory)))
        roundTrip(AccountsFile.serializer(), AccountsFile(1, listOf(card, cash)))
        roundTrip(BudgetsFile.serializer(), BudgetsFile(1, listOf(budgetEur, budgetUsd)))
    }

    @Test
    fun writesTheDocumentedShape() {
        val text = json.encodeToString(Expense.serializer(), foreign)
        for (fragment in listOf(
            """"amount": {
        "minor": 174147,
        "currency": "USD"
    }""",
            """"date": "2026-12-31"""",
            """"at": "2027-01-01T02:05:00Z"""",
            """"zone": "America/New_York"""",
            """"createdAt": "2026-12-16T10:00:00.123Z"""",
            """"source": "SCAN"""",
            """"returnBy": "2027-01-14"""",
        )) {
            assertTrue(fragment in text, "missing $fragment in\n$text")
        }
        // Absent values are written as null, never left out, so readers see every key.
        assertTrue(""""sourceRef": null""" in text, text)
    }

    @Test
    fun pathsFollowTheLayout() {
        val file = ExpenseFile(1, foreign, listOf(receiptPhoto, invoice))
        assertEquals("2026/12/exp-foreign.json", ExportFormat.path(file))
        assertEquals("2026/12/exp-foreign.att-photo.jpg", ExportFormat.path(foreign, receiptPhoto))
        assertEquals("2026/12/exp-foreign.att-invoice.pdf", ExportFormat.path(foreign, invoice))
        assertEquals("2027/01/exp-wallet.json", ExportFormat.path(ExpenseFile(1, walletDraft, emptyList())))
        assertEquals("2024/02/exp-policy.json", ExportFormat.path(ExpenseFile(1, policy, listOf(policyPdf))))
    }

    @Test
    fun everyDateAndInstantHasAFourDigitYear() {
        // Review round 1, m1: the app must never write a file its own schema refuses.
        assertFails { foreign.copy(returnBy = kotlinx.datetime.LocalDate(10000, 1, 1)) }
        assertFails { foreign.copy(warrantyUntil = kotlinx.datetime.LocalDate(1899, 12, 31)) }
        assertFails { foreign.copy(updatedAt = kotlin.time.Instant.parse("+10000-01-01T00:00:00Z")) }
        assertFails { receiptPhoto.copy(addedAt = kotlin.time.Instant.parse("1899-12-31T23:59:59Z")) }
    }

    private fun decodeFails(text: String) =
        assertFails(text) { json.decodeFromString(ExpenseFile.serializer(), text) }.also {
            assertTrue(it is SerializationException || it is IllegalArgumentException, "$it")
        }

    @Test
    fun readerRefusesWhatItCannotTrust() {
        val good = json.encodeToString(ExpenseFile.serializer(), ExpenseFile(1, foreign, listOf(receiptPhoto)))
        decodeFails(good.replace(""""version": 1""", """"version": 2"""))
        decodeFails(good.replace(""""note":""", """"surprise": 1, "note":"""))
        decodeFails(good.replace(""""minor": 174147""", """"minor": 9007199254740992"""))
        decodeFails(good.replace(""""minor": 174147""", """"minor": 1741.47"""))
        decodeFails(good.replace(""""currency": "USD"""", """"currency": "GBP""""))
        decodeFails(good.replace(""""zone": "America/New_York"""", """"zone": "Mars/Olympus""""))
        decodeFails(good.replace(""""date": "2026-12-31"""", """"date": "2026-12-30""""))
        decodeFails(good.replace(""""date": "2026-12-31"""", """"date": "31/12/2026""""))
        decodeFails(good.replace(""""id": "exp-foreign"""", """"id": "../../etc""""))
        decodeFails(good.replace(""""expenseId": "exp-foreign"""", """"expenseId": "exp-other""""))
        decodeFails(good.replace(""""mimeType": "image/jpeg"""", """"mimeType": "text/html""""))
        decodeFails(good.replace(""""merchant": """, """"merchant": null, "x": """))
    }
}
