package app.tillroll.data

import app.tillroll.shared.domain.Account
import app.tillroll.shared.domain.AccountId
import app.tillroll.shared.domain.AccountKind
import app.tillroll.shared.domain.Attachment
import app.tillroll.shared.domain.AttachmentId
import app.tillroll.shared.domain.AttachmentKind
import app.tillroll.shared.domain.Budget
import app.tillroll.shared.domain.BudgetId
import app.tillroll.shared.domain.Category
import app.tillroll.shared.domain.CategoryId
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

// Row <-> domain. Reading a row runs the domain's checks again, so a bad row fails loudly instead of showing wrong
// numbers.

private fun money(
    minor: Long?,
    currency: String?,
): Money? {
    require((minor == null) == (currency == null)) { "amount and currency must both be set or both be null" }
    return if (minor == null) null else Money(minor, Currency.valueOf(currency!!))
}

private fun instant(millis: Long) = Instant.fromEpochMilliseconds(millis)

fun ExpenseEntity.toDomain() =
    Expense(
        id = ExpenseId(id),
        amount = Money(amountMinor, Currency.valueOf(currency)),
        converted = money(convertedMinor, convertedCurrency),
        occurrence = Occurrence(LocalDate.parse(date), at?.let(::instant), TimeZone.of(zone)),
        merchant = merchant,
        categoryId = categoryId?.let(::CategoryId),
        accountId = accountId?.let(::AccountId),
        source = Source.valueOf(source),
        sourceRef = sourceRef,
        status = ExpenseStatus.valueOf(status),
        note = note,
        reimbursement =
            reimbursementStatus?.let {
                Reimbursement(ReimbursementStatus.valueOf(it), money(reimbursedMinor, reimbursedCurrency))
            },
        returnBy = returnBy?.let(LocalDate::parse),
        warrantyUntil = warrantyUntil?.let(LocalDate::parse),
        createdAt = instant(createdAt),
        updatedAt = instant(updatedAt),
    )

fun Expense.toEntity() =
    ExpenseEntity(
        id = id.value,
        amountMinor = amount.minor,
        currency = amount.currency.name,
        convertedMinor = converted?.minor,
        convertedCurrency = converted?.currency?.name,
        date = occurrence.date.toString(),
        at = occurrence.at?.toEpochMilliseconds(),
        zone = occurrence.zone.id,
        merchant = merchant,
        categoryId = categoryId?.value,
        accountId = accountId?.value,
        source = source.name,
        sourceRef = sourceRef,
        status = status.name,
        note = note,
        reimbursementStatus = reimbursement?.status?.name,
        reimbursedMinor = reimbursement?.reimbursed?.minor,
        reimbursedCurrency = reimbursement?.reimbursed?.currency?.name,
        returnBy = returnBy?.toString(),
        warrantyUntil = warrantyUntil?.toString(),
        createdAt = createdAt.toEpochMilliseconds(),
        updatedAt = updatedAt.toEpochMilliseconds(),
    )

fun AttachmentEntity.toDomain() =
    Attachment(
        AttachmentId(id),
        ExpenseId(expenseId),
        AttachmentKind.valueOf(kind),
        mimeType,
        sizeBytes,
        sha256,
        instant(addedAt),
    )

fun Attachment.toEntity() =
    AttachmentEntity(id.value, expenseId.value, kind.name, mimeType, sizeBytes, sha256, addedAt.toEpochMilliseconds())

fun CategoryEntity.toDomain() = Category(CategoryId(id), name, color, archived)

fun Category.toEntity() = CategoryEntity(id.value, name, color, archived)

fun AccountEntity.toDomain() =
    Account(AccountId(id), name, AccountKind.valueOf(kind), Currency.valueOf(currency), walletLabel, archived)

fun Account.toEntity() = AccountEntity(id.value, name, kind.name, currency.name, walletLabel, archived)

fun BudgetEntity.toDomain() =
    Budget(BudgetId(id), categoryKey.ifEmpty { null }?.let(::CategoryId), Money(limitMinor, Currency.valueOf(currency)))

fun Budget.toEntity() = BudgetEntity(id.value, categoryId?.value ?: "", monthlyLimit.minor, monthlyLimit.currency.name)
