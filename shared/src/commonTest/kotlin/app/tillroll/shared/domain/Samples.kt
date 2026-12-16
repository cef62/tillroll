package app.tillroll.shared.domain

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/** Invented sample data covering every field, shared by the domain tests. No real data. */
object Samples {
    val rome = TimeZone.of("Europe/Rome")
    val newYork = TimeZone.of("America/New_York")
    val created = Instant.parse("2026-12-16T10:00:00.123Z")

    val groceries = Category(CategoryId("cat-groceries"), "Spesa & casa ☕", 0xFF4CAF50, archived = false)
    val oldCategory = Category(CategoryId("cat-old"), "Old \"quoted\" name\n", null, archived = true)

    val card = Account(AccountId("acc-card"), "Carta Visa", AccountKind.CARD, Currency.EUR, "Visa •• 1234", false)
    val cash = Account(AccountId("acc-cash"), "Cash", AccountKind.CASH, Currency.USD, null, true)

    /** A Google Pay draft from a Wallet notification. */
    val walletDraft =
        Expense(
            id = ExpenseId("exp-wallet"),
            amount = Money(3350, Currency.EUR),
            converted = null,
            occurrence = Occurrence.of(Instant.parse("2026-12-31T23:30:00Z"), rome),
            merchant = "SumUp  *Bar Centrale",
            categoryId = null,
            accountId = card.id,
            source = Source.GOOGLE_PAY,
            sourceRef = "wallet:0|com.google.android.apps.walletnfcrel|1001|null|10123:1798759800000",
            status = ExpenseStatus.DRAFT,
            note = "",
            reimbursement = null,
            returnBy = null,
            warrantyUntil = null,
            createdAt = created,
            updatedAt = created,
        )

    /** A foreign charge paid with a euro card, a work expense with every optional field set. */
    val foreign =
        Expense(
            id = ExpenseId("exp-foreign"),
            amount = Money.parse("1741.47", Currency.USD),
            converted = Money.parse("1656.83", Currency.EUR),
            occurrence = Occurrence.of(LocalDate(2026, 12, 31), kotlinx.datetime.LocalTime(21, 5), newYork),
            merchant = "Hotel \"Liberty\" — NYC #12",
            categoryId = groceries.id,
            accountId = card.id,
            source = Source.SCAN,
            sourceRef = null,
            status = ExpenseStatus.CONFIRMED,
            note = "conference\r\nline two\ttab {\"json\": true}",
            reimbursement = Reimbursement(ReimbursementStatus.REIMBURSED, Money.parse("1656.83", Currency.EUR)),
            returnBy = LocalDate(2027, 1, 14),
            warrantyUntil = LocalDate(2028, 12, 31),
            createdAt = created,
            updatedAt = Instant.parse("2026-12-17T08:00:00Z"),
        )

    /** A non-receipt proof of payment: an insurance policy as a PDF, entered by hand, with no time known. */
    val policy =
        Expense(
            id = ExpenseId("exp-policy"),
            amount = Money(-125, Currency.EUR),
            converted = null,
            occurrence = Occurrence.of(LocalDate(2024, 2, 29), null, rome),
            merchant = "",
            categoryId = oldCategory.id,
            accountId = null,
            source = Source.MANUAL,
            sourceRef = null,
            status = ExpenseStatus.CONFIRMED,
            note = "refund",
            reimbursement = Reimbursement(ReimbursementStatus.TO_CLAIM, null),
            returnBy = null,
            warrantyUntil = null,
            createdAt = created,
            updatedAt = created,
        )

    val receiptPhoto =
        Attachment(
            AttachmentId("att-photo"),
            foreign.id,
            AttachmentKind.RECEIPT,
            "image/jpeg",
            48_213,
            "a".repeat(64),
            created,
        )
    val invoice =
        receiptPhoto.copy(
            id = AttachmentId("att-invoice"),
            kind = AttachmentKind.INVOICE,
            mimeType = "application/pdf",
        )
    val policyPdf =
        Attachment(
            AttachmentId("att-policy"),
            policy.id,
            AttachmentKind.PROOF,
            "application/pdf",
            1,
            "0".repeat(64),
            created,
        )

    val budgetEur = Budget(BudgetId("bud-eur"), groceries.id, Money(400_00, Currency.EUR))
    val budgetUsd = Budget(BudgetId("bud-usd"), null, Money(Money.MAX_MINOR, Currency.USD))
}
