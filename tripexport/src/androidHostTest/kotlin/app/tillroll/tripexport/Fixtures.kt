package app.tillroll.tripexport

import app.tillroll.shared.domain.AccountKind
import app.tillroll.shared.domain.Attachment
import app.tillroll.shared.domain.AttachmentId
import app.tillroll.shared.domain.AttachmentKind
import app.tillroll.shared.domain.Currency
import app.tillroll.shared.domain.Expense
import app.tillroll.shared.domain.ExpenseId
import app.tillroll.shared.domain.ExpenseStatus
import app.tillroll.shared.domain.Money
import app.tillroll.shared.domain.Occurrence
import app.tillroll.shared.domain.Reimbursement
import app.tillroll.shared.domain.ReimbursementStatus
import app.tillroll.shared.domain.Source
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/** An invented conference trip, shaped like the owner's claim sheet but with no real data. */
object Fixtures {
    private val created = Instant.parse("2026-12-19T10:00:00Z")
    private val rome = TimeZone.of("Europe/Rome")
    private val losAngeles = TimeZone.of("America/Los_Angeles")

    val rates =
        Rates(
            mapOf(
                (Currency.EUR to Currency.USD) to Rate.parse("1.09")!!,
                (Currency.USD to Currency.EUR) to Rate.parse("0.92")!!,
            ),
        )

    fun expense(
        id: String,
        date: String,
        amount: String,
        currency: Currency,
        work: Boolean = true,
        status: ExpenseStatus = ExpenseStatus.CONFIRMED,
        merchant: String = "Shop $id",
        note: String = "",
        converted: Money? = null,
        createdAt: Instant = created,
    ) = Expense(
        id = ExpenseId(id),
        amount = Money.parse(amount, currency),
        converted = converted,
        occurrence = Occurrence(LocalDate.parse(date), null, if (currency == Currency.EUR) rome else losAngeles),
        merchant = merchant,
        categoryId = null,
        accountId = null,
        source = Source.MANUAL,
        sourceRef = null,
        status = status,
        note = note,
        reimbursement = if (work) Reimbursement(ReimbursementStatus.TO_CLAIM, null) else null,
        returnBy = null,
        warrantyUntil = null,
        createdAt = createdAt,
        updatedAt = createdAt,
    )

    fun row(
        expense: Expense,
        category: String?,
        account: AccountKind? = AccountKind.CARD,
    ) = TripRow(expense, category, account)

    /** The trip rows in date order, as [select] returns them. */
    val trip =
        listOf(
            row(expense("e01", "2026-03-02", "180.00", Currency.EUR), "airport parking"),
            row(expense("e02", "2026-03-02", "54.90", Currency.EUR), "travel insurance"),
            row(expense("e03", "2026-03-03", "25.00", Currency.USD), "US sim"),
            row(expense("e04", "2026-03-03", "12.35", Currency.USD), "restaurant"),
            row(expense("e05", "2026-03-04", "6.75", Currency.USD), "supermarket", AccountKind.CASH),
            row(
                expense("e06", "2026-03-05", "1385.29", Currency.USD, converted = Money.parse("1290.00", Currency.EUR)),
                "hotel",
            ),
            row(expense("e07", "2026-03-05", "-4.10", Currency.USD), "restaurant"),
            row(expense("e08", "2026-03-06", "19.99", Currency.USD), "taxi, \"shared\"", null),
            row(expense("e09", "2026-03-07", "33.33", Currency.USD), null),
            row(expense("e10", "2026-03-09", "0.05", Currency.USD), "=fee", AccountKind.OTHER),
        )

    fun attachment(
        id: String,
        expense: String,
        mime: String = "image/jpeg",
        at: Long = 0,
    ) = Attachment(
        AttachmentId(id),
        ExpenseId(expense),
        AttachmentKind.RECEIPT,
        mime,
        100,
        "0".repeat(64),
        Instant.fromEpochMilliseconds(1_800_000_000_000 + at),
    )

    /** A second template using every field and option the first one leaves out. */
    val allFields =
        Template(
            format = Templates.FORMAT,
            name = "All fields, EUR only",
            date = DateStyle.DMY,
            columns =
                listOf(
                    Column("Date", Field.DATE),
                    Column("Shop", Field.MERCHANT),
                    Column("Note", Field.NOTE),
                    Column("Category", Field.CATEGORY),
                    Column("EUR", Field.AMOUNT, Currency.EUR),
                    Column("Paid", Field.PAYMENT, labels = mapOf(PaymentKey.CARD to "cc")),
                ),
            totals = false,
            receipts = "receipt {date} {category}",
        )
}
