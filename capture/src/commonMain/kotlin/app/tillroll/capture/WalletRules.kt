package app.tillroll.capture

import app.tillroll.shared.domain.Currency
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The Google Wallet part of the rules file `rules/rules.json` (ADR 0080). Rules are data, not code, so a changed
 * notification format is fixed by publishing a new file (ADR 0005); step 3B owns the file's `format` and `version`
 * fields, its signature and its refresh.
 *
 * - [packages]: apps whose notifications are payments (Google Wallet).
 * - [ignoredChannels]: notification channels of those apps that never carry a payment (receipt progress).
 * - [currencies]: currency symbols and codes as notifications print them, mapped to the app's currencies.
 * - [templates]: tried in order. Each is a pair of regular expressions matched against the whole title and the whole
 *   text. Named groups: `merchant` and `amount` are required (in either), `card` is optional (the card nickname, used
 *   to pick the account). The `amount` group is read by [WalletParser], which takes its first currency amount.
 */
@Serializable
data class WalletRules(
    val packages: Set<String>,
    val ignoredChannels: Set<String> = emptySet(),
    val currencies: Map<String, Currency>,
    val templates: List<Template>,
) {
    @Serializable
    data class Template(
        val name: String,
        val title: String,
        val text: String,
    ) {
        internal val titleRegex by lazy { Regex(title) }
        internal val textRegex by lazy { Regex(text) }
    }

    init {
        require(packages.isNotEmpty() && packages.none(String::isBlank)) { "packages must be non-blank" }
        require(currencies.isNotEmpty() && currencies.keys.none(String::isBlank)) { "currencies must be non-blank" }
        require(currencies.keys.none { it.any(Char::isDigit) }) { "a currency token cannot contain digits" }
        require(templates.isNotEmpty()) { "no templates" }
        templates.forEach { t ->
            // Compiles both now, so a broken file fails at load time, not on the first payment.
            val groups = groupNames(t.titleRegex.pattern) + groupNames(t.textRegex.pattern)
            require(
                "amount" in groups && "merchant" in groups,
            ) { "template ${t.name} needs amount and merchant groups" }
        }
    }

    /** Whether a notification from [packageName] on [channel] can be a payment. */
    fun reads(
        packageName: String,
        channel: String?,
    ) = packageName in packages && channel !in ignoredChannels

    companion object {
        /** The only `format` this app reads; 3B's loader refuses others before they reach here. */
        const val FORMAT = 1

        private val json = Json { ignoreUnknownKeys = true }

        @Serializable
        private class RulesFile(
            val format: Int,
            val wallet: WalletRules,
        )

        /** Reads the `wallet` part of the whole rules file. Throws on a malformed file or an unknown format. */
        fun parse(rulesFile: String): WalletRules {
            val file = json.decodeFromString<RulesFile>(rulesFile)
            require(file.format == FORMAT) { "rules format ${file.format} is not $FORMAT" }
            return file.wallet
        }

        private fun groupNames(pattern: String) =
            Regex("""\(\?<([A-Za-z][A-Za-z0-9]*)>""")
                .findAll(pattern)
                .map {
                    it.groupValues[1]
                }.toSet()
    }
}
