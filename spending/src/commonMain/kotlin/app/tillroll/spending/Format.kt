package app.tillroll.spending

import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.Money
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth

// ponytail: English formats only (`€1,234.56`, `December 2026`), like ui/Strings.kt; move to locale-aware
// formatting when a second language comes.

/** An amount for display: currency symbol, thousands separators, sign first, e.g. `-€1,741.47`. */
fun Money.display(): String {
    val decimal = toDecimal().removePrefix("-")
    val units = decimal.substringBefore('.')
    val grouped =
        units
            .reversed()
            .chunked(3)
            .joinToString(",")
            .reversed()
    val fraction = decimal.substringAfter('.', "")
    val symbol =
        when (currency) {
            Currency.EUR -> "€"
            Currency.USD -> "$"
        }
    return (if (minor < 0) "-" else "") + symbol + grouped + if (fraction.isEmpty()) "" else ".$fraction"
}

/** E.g. `December 2026`. */
fun YearMonth.display(): String = month.name.lowercase().replaceFirstChar { it.uppercase() } + " $year"

/** E.g. `Dec 10`, for list rows inside a month. */
fun LocalDate.displayShort(): String =
    month.name
        .take(3)
        .lowercase()
        .replaceFirstChar { it.uppercase() } + " $day"

/** E.g. `December 10, 2026`. */
fun LocalDate.display(): String = month.name.lowercase().replaceFirstChar { it.uppercase() } + " $day, $year"

/** A positive amount typed by the user, `250`, `99.50` or `99,50`; null when it is not one. */
fun parseLimit(
    text: String,
    currency: Currency,
): Money? =
    runCatching { Money.parse(text.trim().replace(',', '.'), currency) }
        .getOrNull()
        ?.takeIf { it.minor > 0 }
