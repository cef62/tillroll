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
import com.networknt.schema.InputFormat
import com.networknt.schema.SchemaRegistry
import com.networknt.schema.SpecificationVersion
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The published JSON Schema (for the dashboard and other readers) and the Kotlin encoding must agree: every file the
 * app writes validates, and the schema is strict enough to refuse what the app's reader refuses.
 */
class ExportSchemaTest {
    private val schema =
        SchemaRegistry
            .withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
            .getSchema(File("../docs/export/export-v1.schema.json").readText(), InputFormat.JSON)

    private fun errors(text: String) =
        schema.validate(text, InputFormat.JSON).map {
            "${it.instanceLocation} ${it.message}"
        }

    private val json = ExportFormat.json

    private val files =
        listOf(
            json.encodeToString(ExpenseFile.serializer(), ExpenseFile(1, foreign, listOf(receiptPhoto, invoice))),
            json.encodeToString(ExpenseFile.serializer(), ExpenseFile(1, policy, listOf(policyPdf))),
            json.encodeToString(ExpenseFile.serializer(), ExpenseFile(1, walletDraft, emptyList())),
            json.encodeToString(CategoriesFile.serializer(), CategoriesFile(1, listOf(groceries, oldCategory))),
            json.encodeToString(AccountsFile.serializer(), AccountsFile(1, listOf(card, cash))),
            json.encodeToString(BudgetsFile.serializer(), BudgetsFile(1, listOf(budgetEur, budgetUsd))),
        )

    @Test
    fun everyFileTheAppWritesValidates() {
        for (f in files) assertEquals(emptyList(), errors(f), f)
    }

    @Test
    fun schemaRefusesWhatTheReaderRefuses() {
        val expense = files[0]
        for ((from, to) in listOf(
            """"version": 1""" to """"version": 2""",
            """"note":""" to """"surprise": 1, "note":""",
            """"minor": 174147""" to """"minor": 9007199254740992""",
            """"minor": 174147""" to """"minor": 1741.47""",
            """"currency": "USD"""" to """"currency": "GBP"""",
            """"id": "exp-foreign"""" to """"id": "../../etc"""",
            """"mimeType": "image/jpeg"""" to """"mimeType": "text/html"""",
            """"sourceRef": null,""" to "",
            """"createdAt": "2026-12-16T10:00:00.123Z"""" to """"createdAt": "2026-12-16T10:00:00.123456Z"""",
        )) {
            assertTrue(from in expense, from)
            assertTrue(errors(expense.replace(from, to)).isNotEmpty(), "schema accepts $to")
        }
        // Review round 1, m2: blank strings and non-positive limits.
        for ((file, from, to) in listOf(
            Triple(files[2], """"sourceRef": "${walletDraft.sourceRef}"""", """"sourceRef": "  """"),
            Triple(files[3], """"name": "${groceries.name}"""", """"name": " \n""""),
            Triple(files[4], """"walletLabel": "${card.walletLabel}"""", """"walletLabel": " """"),
            Triple(files[5], """"minor": 40000""", """"minor": -5"""),
            Triple(files[5], """"minor": 40000""", """"minor": 0"""),
        )) {
            assertTrue(from in file, from)
            assertTrue(errors(file.replace(from, to)).isNotEmpty(), "schema accepts $to")
        }
    }
}
