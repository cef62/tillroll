package app.tillroll.shared.domain

import kotlinx.datetime.number
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Export layout v1 (ADR 0051, refines ADR 0006). In the folder the user picks:
 *
 * - `YYYY/MM/<expense id>.json`: one [ExpenseFile] per expense, foldered by [Occurrence.date].
 * - `YYYY/MM/<expense id>.<attachment id>.<ext>`: each attachment's plain bytes.
 * - `categories.json`, `accounts.json`, `budgets.json` at the root.
 *
 * Every file carries `"version": 1`; a reader refuses a version it does not know and keys it does not know.
 * The JSON Schema is `docs/export/export-v1.schema.json`.
 */
object ExportFormat {
    const val VERSION = 1

    val json =
        Json {
            prettyPrint = true
            encodeDefaults = true
        }

    fun folder(occurrence: Occurrence): String {
        val d = occurrence.date
        return d.year.toString().padStart(4, '0') + "/" +
            d.month.number
                .toString()
                .padStart(2, '0')
    }

    fun path(file: ExpenseFile): String = "${folder(file.expense.occurrence)}/${file.expense.id}.json"

    fun path(
        expense: Expense,
        attachment: Attachment,
    ): String = "${folder(expense.occurrence)}/${expense.id}.${attachment.id}.${attachment.extension}"
}

private fun checkVersion(version: Int) =
    require(version == ExportFormat.VERSION) { "unsupported export version $version" }

@Serializable
data class ExpenseFile(
    val version: Int,
    val expense: Expense,
    val attachments: List<Attachment>,
) {
    init {
        checkVersion(version)
        require(attachments.all { it.expenseId == expense.id }) { "attachment of another expense in ${expense.id}" }
        require(attachments.distinctBy { it.id }.size == attachments.size) { "duplicate attachment in ${expense.id}" }
    }
}

@Serializable
data class CategoriesFile(
    val version: Int,
    val categories: List<Category>,
) {
    init {
        checkVersion(version)
    }
}

@Serializable
data class AccountsFile(
    val version: Int,
    val accounts: List<Account>,
) {
    init {
        checkVersion(version)
    }
}

@Serializable
data class BudgetsFile(
    val version: Int,
    val budgets: List<Budget>,
) {
    init {
        checkVersion(version)
    }
}
