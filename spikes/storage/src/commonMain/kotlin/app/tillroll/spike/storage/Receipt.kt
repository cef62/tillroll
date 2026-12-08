package app.tillroll.spike.storage

import androidx.room3.Entity
import androidx.room3.PrimaryKey
import kotlinx.serialization.Serializable

/**
 * Provisional receipt record for the spike. The real domain type and the frozen JSON schema come in step 2.0a.
 * Money is integer minor units plus an ISO 4217 code (ADR 0013); [date] is an ISO `YYYY-MM-DD` local date.
 */
@Serializable
@Entity(tableName = "receipt")
data class Receipt(
    @PrimaryKey val id: String,
    val date: String,
    val shop: String,
    val totalMinor: Long,
    val currency: String,
    val kind: String,
    val payment: String?,
    val category: String?,
    val note: String?,
    val hasImage: Boolean,
    val createdAtMillis: Long,
)
