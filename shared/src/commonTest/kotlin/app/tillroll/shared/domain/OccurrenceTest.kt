package app.tillroll.shared.domain

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.time.Instant

class OccurrenceTest {
    private val rome = TimeZone.of("Europe/Rome")
    private val newYork = TimeZone.of("America/New_York")
    private val la = TimeZone.of("America/Los_Angeles")

    @Test
    fun dateIsTheLocalDateAtThePlaceOfPurchase() {
        // 23:30 UTC on 31 December is already 1 January in Rome: January's month and folder.
        val rome = Occurrence.of(Instant.parse("2026-12-31T23:30:00Z"), rome)
        assertEquals(LocalDate(2027, 1, 1), rome.date)
        assertEquals(YearMonth(2027, 1), rome.month)
        // 21:00 in Los Angeles on 31 December is 06:00 on 1 January in Rome, but the receipt says December.
        val la = Occurrence.of(LocalDate(2026, 12, 31), LocalTime(21, 0), la)
        assertEquals(Instant.parse("2027-01-01T05:00:00Z"), la.at)
        assertEquals(YearMonth(2026, 12), la.month)
        assertEquals("2026/12", ExportFormat.folder(la))
    }

    @Test
    fun aPrintedDateWithoutTimeHasNoInstant() {
        val o = Occurrence.of(LocalDate(2024, 2, 29), null, newYork)
        assertNull(o.at)
        assertEquals(YearMonth(2024, 2), o.month)
    }

    @Test
    fun daylightSavingEdges() {
        // Rome springs forward at 02:00 on 29 March 2026: 02:30 does not exist and moves to 03:30 CEST.
        val gap = Occurrence.of(LocalDate(2026, 3, 29), LocalTime(2, 30), rome)
        assertEquals(Instant.parse("2026-03-29T01:30:00Z"), gap.at)
        // Rome falls back at 03:00 on 25 October 2026: 02:30 happens twice; a printed time takes the earlier one.
        val overlap = Occurrence.of(LocalDate(2026, 10, 25), LocalTime(2, 30), rome)
        assertEquals(Instant.parse("2026-10-25T00:30:00Z"), overlap.at)
        // An exact instant in the repeated hour keeps its own offset: no hour is lost on a round trip.
        val second = Instant.parse("2026-10-25T01:30:00Z")
        assertEquals(second, Occurrence.of(second, rome).at)
        assertEquals(LocalDate(2026, 10, 25), Occurrence.of(second, rome).date)
    }

    @Test
    fun aPrintedTimeOnASkippedDayKeepsTheDateWithoutAnInstant() {
        // Samoa skipped 30 December 2011 (review round 1, m3).
        val o = Occurrence.of(LocalDate(2011, 12, 30), LocalTime(12, 0), TimeZone.of("Pacific/Apia"))
        assertEquals(LocalDate(2011, 12, 30), o.date)
        assertNull(o.at)
    }

    @Test
    fun theSameInstantLandsOnDifferentDatesByZone() {
        val at = Instant.parse("2026-06-30T23:30:00Z")
        assertEquals(LocalDate(2026, 7, 1), Occurrence.of(at, rome).date)
        assertEquals(LocalDate(2026, 6, 30), Occurrence.of(at, newYork).date)
        assertEquals(LocalDate(2026, 7, 1), Occurrence.of(at, TimeZone.of("Pacific/Kiritimati")).date)
        assertEquals(LocalDate(2026, 6, 30), Occurrence.of(at, TimeZone.of("Pacific/Pago_Pago")).date)
    }

    @Test
    fun rejectsInconsistentOrOutOfRangeValues() {
        assertFailsWith<IllegalArgumentException> {
            Occurrence(LocalDate(2026, 12, 31), Instant.parse("2026-12-31T23:30:00Z"), rome)
        }
        assertFailsWith<IllegalArgumentException> {
            Occurrence(LocalDate(2026, 1, 1), Instant.parse("2026-01-01T10:00:00.000001Z"), rome)
        }
        assertFailsWith<IllegalArgumentException> { Occurrence(LocalDate(1899, 12, 31), null, rome) }
        assertFailsWith<IllegalArgumentException> { Occurrence(LocalDate(10000, 1, 1), null, rome) }
        assertFailsWith<IllegalArgumentException> { Occurrence.of(Instant.parse("1899-12-31T12:00:00Z"), rome) }
    }

    @Test
    fun clockReadingsAreCutToMilliseconds() {
        val fine = Instant.fromEpochSeconds(1_798_759_800, 123_456_789)
        assertEquals(Instant.fromEpochSeconds(1_798_759_800, 123_000_000), fine.toMillis())
    }
}
