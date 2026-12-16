package app.tillroll.spending

import app.tillroll.shared.domain.Category
import app.tillroll.shared.domain.CategoryId
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseStatus
import kotlin.time.Instant

/**
 * Suggests a category for a shop from the user's own past choices (ADR 0100).
 *
 * Only confirmed expenses teach it: a draft's category is the learner's own guess, and learning from it would
 * repeat a wrong guess forever. Per shop, the most recently edited expense wins, so one correction changes the next
 * suggestion. Archived categories are never suggested. Shops match on [shopKey]; a shop seen only under a longer
 * name (`ESSELUNGA VIA ROMA MILANO` on the receipt, `Esselunga` in Google Wallet) matches on its first word when
 * every learned shop starting with that word agrees on one category.
 */
class CategoryLearner private constructor(
    private val byShop: Map<String, CategoryId>,
    private val byFirstWord: Map<String, CategoryId>,
) {
    fun suggest(merchant: String): CategoryId? {
        val key = shopKey(merchant) ?: return null
        return byShop[key] ?: byFirstWord[key.substringBefore(' ')]
    }

    companion object {
        // ponytail: rebuilt from every expense on each call, O(n); cache the learner per data version when n grows
        // past a few thousand expenses.
        fun learn(
            expenses: Iterable<Expense>,
            categories: Iterable<Category>,
        ): CategoryLearner {
            val active = categories.filterNot { it.archived }.mapTo(HashSet()) { it.id }
            val latest = HashMap<String, Choice>()
            for (expense in expenses) {
                if (expense.status != ExpenseStatus.CONFIRMED) continue
                val category = expense.categoryId?.takeIf { it in active } ?: continue
                val key = shopKey(expense.merchant) ?: continue
                val choice = Choice(expense.updatedAt, expense.id.value, category)
                if (latest[key]?.let { choice > it } != false) latest[key] = choice
            }
            val byShop = latest.mapValues { it.value.category }
            val byFirstWord =
                byShop.entries
                    .groupBy({ it.key.substringBefore(' ') }, { it.value })
                    .mapNotNull { (word, ids) -> ids.distinct().singleOrNull()?.let { word to it } }
                    .toMap()
            return CategoryLearner(byShop, byFirstWord)
        }
    }

    /** Later edit wins; the expense id breaks ties so the result never depends on input order. */
    private data class Choice(
        val at: Instant,
        val tieBreak: String,
        val category: CategoryId,
    ) : Comparable<Choice> {
        override fun compareTo(other: Choice) = compareValuesBy(this, other, Choice::at, Choice::tieBreak)
    }
}

// Words the same shop prints or omits (`S.p.A.`, `Inc.`, `The`): never part of the shop's name.
private val IGNORED_WORDS =
    setOf("srl", "srls", "spa", "snc", "sas", "inc", "llc", "ltd", "co", "corp", "corporation", "gmbh", "the")

// Card terminals put their own name first (`SumUp *Bar Centrale`, `SQ *Coffee`): dropped when a name follows.
private val TERMINAL_PREFIXES = setOf("sumup", "sq", "zettle", "izettle", "paypal", "nexi", "satispay")

/**
 * The comparable form of a shop name: lower case, dots and apostrophes dropped (`S.p.A.` → `spa`, `McDonald's` →
 * `mcdonalds`), other punctuation as spaces, words with digits (store numbers, dates) and legal forms removed, and a
 * card terminal's leading name dropped. Null when nothing is left.
 */
internal fun shopKey(merchant: String): String? =
    merchant
        .lowercase()
        .filterNot { it == '.' || it == '\'' || it == '’' }
        .map { if (it.isLetterOrDigit()) it else ' ' }
        .joinToString("")
        .split(' ')
        .filter { it.isNotEmpty() && it.none(Char::isDigit) && it !in IGNORED_WORDS }
        .let { if (it.size > 1 && it[0] in TERMINAL_PREFIXES) it.drop(1) else it }
        .joinToString(" ")
        .ifEmpty { null }
