package app.tillroll.shared.domain

import kotlinx.serialization.Serializable

/** ISO 4217 currencies the app supports (ADR 0013). Adding one is an enum entry plus an ADR. */
@Serializable
enum class Currency(
    val minorDigits: Int,
) {
    EUR(2),
    USD(2),
}

/**
 * An amount in integer minor units (cents) of one currency, never a floating-point number (ADR 0050).
 * Negative amounts are refunds. [minor] is bounded to ±(2^53 - 1) so JavaScript and `jq` read every export exactly
 * (ADR 0040). There is no constructor without a currency, and sums across currencies are refused: totals stay per
 * currency, with no conversion (ADR 0050).
 */
@Serializable
data class Money(
    val minor: Long,
    val currency: Currency,
) {
    init {
        require(minor in -MAX_MINOR..MAX_MINOR) { "amount out of range: $minor" }
    }

    // Both sides are within ±2^53, so the Long sum cannot overflow; init rejects a result past the bound.
    operator fun plus(other: Money): Money = Money(minor + sameCurrency(other).minor, currency)

    operator fun minus(other: Money): Money = Money(minor - sameCurrency(other).minor, currency)

    operator fun unaryMinus(): Money = Money(-minor, currency)

    /** Exact decimal form with a point, e.g. `-1741.47`. */
    fun toDecimal(): String {
        val digits = currency.minorDigits
        val abs = if (minor < 0) -minor else minor
        val text = abs.toString().padStart(digits + 1, '0')
        val units = text.dropLast(digits)
        val fraction = text.takeLast(digits)
        return (if (minor < 0) "-" else "") + if (digits == 0) units else "$units.$fraction"
    }

    override fun toString(): String = "$currency ${toDecimal()}"

    private fun sameCurrency(other: Money): Money {
        require(
            other.currency == currency,
        ) { "cannot combine $currency and ${other.currency}: totals stay per currency" }
        return other
    }

    companion object {
        const val MAX_MINOR: Long = (1L shl 53) - 1

        fun zero(currency: Currency) = Money(0, currency)

        /**
         * Parses a plain decimal with a point and at most the currency's minor digits: `1741.47`, `-3`, `0.5`.
         * No grouping, no comma, no symbol: locale-aware parsing belongs to the scan and Wallet parsers.
         */
        fun parse(
            decimal: String,
            currency: Currency,
        ): Money {
            val match =
                requireNotNull(Regex("""(-?)(\d{1,16})(?:\.(\d+))?""").matchEntire(decimal)) {
                    "not a plain decimal: '$decimal'"
                }
            val (sign, units, fraction) = match.destructured
            require(fraction.length <= currency.minorDigits) { "too many decimals for $currency: '$decimal'" }
            val minor = (units + fraction.padEnd(currency.minorDigits, '0')).toLong()
            return Money(if (sign == "-") -minor else minor, currency)
        }
    }
}

/** Sums per currency; never converts between currencies (ADR 0050). */
fun Iterable<Money>.totals(): Map<Currency, Money> =
    groupBy { it.currency }.mapValues { (currency, list) -> list.fold(Money.zero(currency), Money::plus) }
