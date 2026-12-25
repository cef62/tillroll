package app.tillroll.spending.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.tillroll.shared.domain.Category
import app.tillroll.shared.ui.components.AmountText
import app.tillroll.shared.ui.components.EmptyState
import app.tillroll.shared.ui.components.ScreenScaffold
import app.tillroll.shared.ui.components.SectionHeader
import app.tillroll.shared.ui.components.TillrollIcons
import app.tillroll.spending.AlertLevel
import app.tillroll.spending.BudgetStatus
import app.tillroll.spending.CategorySpend
import app.tillroll.spending.CurrencySpend
import app.tillroll.spending.MonthSummary
import app.tillroll.spending.display

/**
 * The month view (Overview tab): limit alerts, then per currency the total, the limit on all spending and one bar
 * per category. Bars compare categories within one currency; currencies are never added together (ADR 0050).
 */
@Composable
fun MonthScreen(
    summary: MonthSummary,
    categories: List<Category>,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val month = summary.month.display()
    ScreenScaffold(SpendingStrings.OVERVIEW, modifier) { padding ->
        if (summary.currencies.isEmpty()) {
            // Not inside the LazyColumn: EmptyState scrolls itself, and a scroller cannot sit in an unbounded one.
            Column(Modifier.padding(padding)) {
                MonthSwitcher(month, onPrevious, onNext)
                EmptyState(
                    TillrollIcons.Overview,
                    SpendingStrings.noSpending(month),
                    SpendingStrings.NO_SPENDING_BODY,
                    Modifier.weight(1f),
                )
            }
        } else {
            LazyColumn(contentPadding = padding) {
                item { MonthSwitcher(month, onPrevious, onNext) }
                items(summary.alerts) { AlertCard(it, alertMessage(it, categories)) }
                summary.currencies.forEach { currency ->
                    item { CurrencyHeader(currency) }
                    val largest = currency.categories.maxOfOrNull { it.spent.minor }?.coerceAtLeast(1) ?: 1
                    items(currency.categories) { CategoryBar(it, largest) }
                }
            }
        }
    }
}

@Composable
internal fun MonthSwitcher(
    month: String,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onPrevious) {
            Icon(SpendingIcons.Previous, contentDescription = SpendingStrings.PREVIOUS_MONTH)
        }
        Text(
            month,
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        IconButton(onClick = onNext) { Icon(SpendingIcons.Next, contentDescription = SpendingStrings.NEXT_MONTH) }
    }
}

@Composable
private fun AlertCard(
    status: BudgetStatus,
    message: String,
) {
    val over = status.level == AlertLevel.OVER
    val colors =
        if (over) {
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            )
        } else {
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        }
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), colors = colors) {
        Text(message, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun CurrencyHeader(currency: CurrencySpend) {
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        SectionHeader(SpendingStrings.currency(currency.total.currency))
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            AmountText(currency.total.display(), style = MaterialTheme.typography.headlineMedium)
            Text(
                SpendingStrings.expenses(currency.count),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            currency.overall?.let { overall ->
                Bar(overall.percent / 100f, levelColor(overall.level, MaterialTheme.colorScheme.primary))
                Text(
                    SpendingStrings.overallUsed(overall.percent, overall.limit.display()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CategoryBar(
    row: CategorySpend,
    largest: Long,
) {
    val base = row.category?.color?.let { Color(it) } ?: MaterialTheme.colorScheme.primary
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                row.category?.name ?: SpendingStrings.NO_CATEGORY,
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
            )
            AmountText(row.spent.display())
        }
        Bar(row.spent.minor.toFloat() / largest, levelColor(row.budget?.level, base))
        row.budget?.let {
            Text(
                SpendingStrings.used(it.percent, it.limit.display()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A horizontal bar filled to [fraction] (clamped to 0..1). Decoration: the text next to it carries the numbers. */
@Composable
internal fun Bar(
    fraction: Float,
    color: Color,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(color))
    }
}

@Composable
internal fun levelColor(
    level: AlertLevel?,
    normal: Color,
): Color =
    when (level) {
        AlertLevel.OVER -> MaterialTheme.colorScheme.error
        AlertLevel.NEAR -> MaterialTheme.colorScheme.tertiary
        else -> normal
    }

/** The alert for a budget at 80 % or more, as the dashboard card and the system notification show it. */
fun alertMessage(
    status: BudgetStatus,
    categories: List<Category>,
): String {
    val name = categoryName(status, categories)
    return if (status.level == AlertLevel.OVER) {
        SpendingStrings.over(name, status.spent.display(), status.limit.display())
    } else {
        SpendingStrings.near(name, status.percent, status.limit.display())
    }
}

internal fun categoryName(
    status: BudgetStatus,
    categories: List<Category>,
): String =
    status.budget.categoryId?.let { id -> categories.firstOrNull { it.id == id }?.name ?: SpendingStrings.NO_CATEGORY }
        ?: SpendingStrings.ALL_SPENDING
