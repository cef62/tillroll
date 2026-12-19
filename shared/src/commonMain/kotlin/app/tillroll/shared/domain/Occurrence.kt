package app.tillroll.shared.domain

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.YearMonth
import kotlinx.datetime.atTime
import kotlinx.datetime.serializers.TimeZoneSerializer
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.yearMonth
import kotlinx.serialization.Serializable
import kotlin.time.Instant

/**
 * When and where an expense happened (ADR 0050).
 *
 * [date] is the calendar date at the place of purchase, as the receipt prints it. Months, budgets and export folders
 * use it, so a purchase at 21:00 on 31 December in New York stays in December although it is already January in
 * Italy. [at] is the exact instant when a source knows it (a Wallet notification, a receipt with a time), used to
 * match a scan to a payment. [zone] is the IANA time zone of the place.
 */
@Serializable
data class Occurrence(
    val date: LocalDate,
    val at: Instant?,
    @Serializable(with = TimeZoneSerializer::class) val zone: TimeZone,
) {
    init {
        requireYear(date)
        if (at != null) {
            requireMillis(at)
            val local = at.toLocalDateTime(zone).date
            require(local == date) { "$at is $local in $zone, not $date" }
        }
    }

    val month: YearMonth get() = date.yearMonth

    companion object {
        /** An exact instant, e.g. a Wallet notification's post time, seen in the phone's zone at that moment. */
        fun of(
            at: Instant,
            zone: TimeZone,
        ) = Occurrence(at.toLocalDateTime(zone).date, at, zone)

        /**
         * A printed date with an optional printed time. A time inside a daylight-saving gap moves forward by the
         * gap; in the repeated autumn hour the earlier instant is taken. If the zone skipped the printed date
         * (Samoa, 30 December 2011) the instant is dropped and the printed date kept.
         */
        fun of(
            date: LocalDate,
            time: LocalTime?,
            zone: TimeZone,
        ): Occurrence {
            val at = time?.let { date.atTime(it).toInstant(zone) }
            return Occurrence(date, at?.takeIf { it.toLocalDateTime(zone).date == date }, zone)
        }
    }
}

/**
 * Instants are stored to the millisecond (database and export), so the domain refuses finer ones instead of
 * silently changing them on a round trip. Use [toMillis] on a clock reading.
 */
internal fun requireMillis(instant: Instant) {
    require(instant.nanosecondsOfSecond % 1_000_000 == 0) { "$instant is finer than a millisecond" }
    require(instant in MIN_INSTANT..MAX_INSTANT) { "instant out of range: $instant" }
}

// Four-digit years only: export folders are `YYYY` and the JSON Schema's date patterns have four digits.
private val MIN_INSTANT = Instant.parse("1900-01-01T00:00:00Z")
private val MAX_INSTANT = Instant.parse("9999-12-31T23:59:59.999Z")

internal fun requireYear(date: LocalDate) = require(date.year in 1900..9999) { "date out of range: $date" }

/** Drops sub-millisecond digits, e.g. `Clock.System.now().toMillis()`. */
fun Instant.toMillis(): Instant = Instant.fromEpochMilliseconds(toEpochMilliseconds())
