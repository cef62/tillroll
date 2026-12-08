package app.tillroll.spike.storage

import androidx.room3.ConstructedBy
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor

@Dao
interface ReceiptDao {
    @Insert
    suspend fun insertAll(receipts: List<Receipt>)

    @Query("SELECT * FROM receipt ORDER BY id")
    suspend fun all(): List<Receipt>
}

// exportSchema off: spike only. The real database exports schemas for migration tests (step 2.0a).
@Database(entities = [Receipt::class], version = 1, exportSchema = false)
@ConstructedBy(SpikeRoomDbConstructor::class)
abstract class SpikeRoomDb : RoomDatabase() {
    abstract fun receipts(): ReceiptDao
}

// The Room compiler generates the `actual` implementations.
@Suppress("KotlinNoActualForExpect")
expect object SpikeRoomDbConstructor : RoomDatabaseConstructor<SpikeRoomDb> {
    override fun initialize(): SpikeRoomDb
}
