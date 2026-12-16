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
 * suggestion, including a change to no category. Archived categories are never suggested. Shops match on [shopKey]; a shop seen only under a longer
 * name (`ESSELUNGA VIA ROMA MILANO` on the receipt, `Esselunga` in Google Wallet) matches on its first word when
 * every learned shop starting with that word agrees on one category and the word is not an article.
 */
class CategoryLearner private constructor(
    // A null value: the user's latest choice for this shop was no category.
    private val byShop: Map<String, CategoryId?>,
    private val byFirstWord: Map<String, CategoryId>,
) {
    fun suggest(merchant: String): CategoryId? {
        val key = shopKey(merchant) ?: return null
        if (key in byShop) return byShop[key]
        return key.substringBefore(' ').takeIf(::isNameWord)?.let(byFirstWord::get)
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
                // No category is a choice too (clearing a wrong one sticks); an archived one is skipped.
                val category = expense.categoryId
                if (category != null && category !in active) continue
                val key = shopKey(expense.merchant) ?: continue
                val choice = Choice(expense.updatedAt, expense.id.value, category)
                if (latest[key]?.let { choice > it } != false) latest[key] = choice
            }
            val byShop = latest.mapValues { it.value.category }
            val byFirstWord =
                byShop.entries
                    // A shop last left without a category neither proposes nor blocks a first-word match.
                    .filter { it.value != null && isNameWord(it.key.substringBefore(' ')) }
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
        val category: CategoryId?,
    ) : Comparable<Choice> {
        override fun compareTo(other: Choice) = compareValuesBy(this, other, Choice::at, Choice::tieBreak)
    }
}

// Words the same shop prints or omits (`S.p.A.`, `Inc.`, `The`): never part of the shop's name.
private val IGNORED_WORDS =
    setOf("srl", "srls", "spa", "snc", "sas", "inc", "llc", "ltd", "co", "corp", "corporation", "gmbh", "the")

// Articles and prepositions that start many unrelated Italian shop names (`La Rinascente`, `La Piadineria`).
private val FUNCTION_WORDS =
    setOf("il", "lo", "la", "le", "gli", "da", "di", "del", "dal", "dei", "della", "al", "alla")

/** Whether a shop's first word is distinctive enough to match other names starting with it. */
private fun isNameWord(word: String) = word.length >= 3 && word !in FUNCTION_WORDS

// Legal forms that are never a shop's whole name (unlike `spa`, `co`, `the`).
private val LEGAL_ONLY = setOf("srl", "srls", "snc", "sas", "inc", "llc", "ltd", "corp", "corporation", "gmbh")

// Card terminals put their own name first (`SumUp *Bar Centrale`, `SQ *Coffee`): dropped when a name follows.
private val TERMINAL_PREFIXES = setOf("sumup", "sq", "zettle", "izettle", "paypal", "nexi", "satispay")

/**
 * The comparable form of a shop name: lower case, dots and apostrophes dropped (`S.p.A.` → `spa`, `McDonald's` →
 * `mcdonalds`), other punctuation as spaces; then a card terminal's leading name dropped, words with digits (store
 * numbers, dates) removed, and legal forms removed unless a lone word could be the name (a shop called "Spa"). Null
 * when nothing is left.
 */
internal fun shopKey(merchant: String): String? =
    merchant
        .lowercase()
        .filterNot { it == '.' || it == '\'' || it == '’' }
        .map { if (it.isLetterOrDigit()) it else ' ' }
        .joinToString("")
        .split(' ')
        .filter { it.isNotEmpty() }
        .let { if (it.size > 1 && it[0] in TERMINAL_PREFIXES) it.drop(1) else it }
        .filter { it.none(Char::isDigit) }
        // A lone word is the name unless it can only be a legal form: "Spa #77" is a shop, "SRL 0042" is not.
        .let { words -> words.filter { it !in if (words.size == 1) LEGAL_ONLY else IGNORED_WORDS } }
        .joinToString(" ")
        .ifEmpty { null }
