package app.tillroll.spike.storage

import kotlin.random.Random

/**
 * Deterministic synthetic receipts: EUR and USD, Italian and US shops, accents, emoji, quotes, newlines, leap days,
 * month and year edges, zero and large totals, refunds, and payments without an image. No real data.
 */
fun syntheticReceipts(
    count: Int,
    seed: Int = 1,
): List<Imported> {
    val rnd = Random(seed)
    val shops =
        listOf(
            "Esselunga",
            "Caffè Città",
            "Trader Joe's",
            "Bar \"Da Gino\"",
            "Whole Foods Market #1042",
            "Farmacia Sant'Ambrogio",
            "7-Eleven",
            "Pasticceria ☕ 🍰",
            "Walgreens\\Main St",
            "Ñandú & Co.",
        )
    val notes = listOf(null, "", "pranzo\ncon clienti", "tip 20%", "line1\r\nline2\ttab", "{\"json\":true}")
    return List(count) { i ->
        // Fixed edge dates at fixed indices, random dates elsewhere.
        val edges = listOf("2024-02-29", "2025-12-31", "2026-01-01", "2024-12-31", "2025-01-01")
        val year = 2024 + rnd.nextInt(3)
        val month = 1 + rnd.nextInt(12)
        val date =
            if (i % 50 < edges.size) {
                edges[i % 50]
            } else {
                "$year-${pad(month)}-${pad(1 + rnd.nextInt(daysIn(year, month)))}"
            }
        val usd = rnd.nextBoolean()
        val hasImage = i % 4 != 0 // Google Pay payments have no photo
        val r =
            Receipt(
                id = "r" + (100000 + i) + "-" + rnd.nextLong().toULong().toString(16),
                date = date,
                shop = shops[rnd.nextInt(shops.size)],
                // Zero, the Long extremes and a refund, then ordinary totals.
                totalMinor =
                    when (i % 97) {
                        0 -> 0L
                        1 -> Long.MAX_VALUE
                        2 -> -1250L
                        3 -> Long.MIN_VALUE
                        else -> rnd.nextLong(1, 500_00)
                    },
                currency = if (usd) "USD" else "EUR",
                kind = if (hasImage) "receipt" else "payment",
                payment = listOf(null, "card", "cash", "google_pay")[rnd.nextInt(4)],
                category = listOf(null, "groceries", "travel", "café")[rnd.nextInt(4)],
                note = notes[rnd.nextInt(notes.size)],
                hasImage = hasImage,
                createdAtMillis = 1_700_000_000_000L + rnd.nextLong(0, 100_000_000_000L),
            )
        Imported(r, if (hasImage) rnd.nextBytes(1024 + rnd.nextInt(32 * 1024)) else null)
    }
}

private fun pad(n: Int) = n.toString().padStart(2, '0')

private fun daysIn(
    year: Int,
    month: Int,
) = when (month) {
    2 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
    4, 6, 9, 11 -> 30
    else -> 31
}
