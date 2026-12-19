package app.tillroll.shared.domain

import kotlinx.serialization.Serializable
import kotlin.jvm.JvmInline
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

// Ids are random UUIDs in text form. They name export files (ADR 0051), so only letters, digits and `-` are allowed.
private val ID = Regex("[A-Za-z0-9-]{1,64}")

private fun checkId(value: String) = require(ID.matches(value)) { "bad id '$value'" }

@OptIn(ExperimentalUuidApi::class)
fun newId(): String = Uuid.random().toString()

@Serializable
@JvmInline
value class ExpenseId(
    val value: String,
) {
    init {
        checkId(value)
    }

    override fun toString() = value
}

@Serializable
@JvmInline
value class CategoryId(
    val value: String,
) {
    init {
        checkId(value)
    }

    override fun toString() = value
}

@Serializable
@JvmInline
value class AccountId(
    val value: String,
) {
    init {
        checkId(value)
    }

    override fun toString() = value
}

@Serializable
@JvmInline
value class AttachmentId(
    val value: String,
) {
    init {
        checkId(value)
    }

    override fun toString() = value
}

@Serializable
@JvmInline
value class BudgetId(
    val value: String,
) {
    init {
        checkId(value)
    }

    override fun toString() = value
}
