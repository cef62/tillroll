package app.tillroll.tripexport

import kotlinx.datetime.LocalDate

/** The ECB's euro reference rate for USD on [date]: 1 EUR = [usdPerEur] USD. */
data class EcbRate(
    val date: LocalDate,
    val usdPerEur: Rate,
)

/** The ECB daily reference rates file, public and keyless (ADR 0170). */
const val ECB_DAILY_URL = "https://www.ecb.europa.eu/stats/eurofxref/eurofxref-daily.xml"

/**
 * Reads the USD rate and its date from the ECB daily file (`<Cube time='2026-12-18'>` holding
 * `<Cube currency='USD' rate='1.0423'/>`). Null if either is missing or unreadable: the screen then keeps the last rate.
 */
fun parseEcbDaily(xml: String): EcbRate? {
    val date = Regex("""time=['"](\d{4}-\d{2}-\d{2})['"]""").find(xml)?.groupValues?.get(1) ?: return null
    val rate = Regex("""currency=['"]USD['"]\s+rate=['"]([0-9.]+)['"]""").find(xml)?.groupValues?.get(1) ?: return null
    return EcbRate(runCatching { LocalDate.parse(date) }.getOrNull() ?: return null, Rate.parse(rate) ?: return null)
}
