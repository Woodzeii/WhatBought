package com.example.smartbudget.data.local

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "inbox")
data class InboxEntry(
    @PrimaryKey val token: String,
    val source: String,
    val posted: Long,
    val partner: String? = null,
    val state: String = "OPEN"
)

@Entity(tableName = "payment_events")
data class PaymentEvent(@PrimaryKey val fingerprint: String, val posted: Long)

@Dao
interface InboxDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun record(event: PaymentEvent): Long

    @Query("DELETE FROM payment_events WHERE posted < :before")
    suspend fun pruneEvents(before: Long)

    @Query("SELECT * FROM inbox WHERE state='OPEN' ORDER BY posted DESC")
    fun observe(): Flow<List<InboxEntry>>

    @Query("SELECT * FROM inbox WHERE token=:key OR partner=:key LIMIT 1")
    suspend fun find(key: String): InboxEntry?

    @Query("SELECT * FROM inbox WHERE source!=:source AND partner IS NULL AND posted BETWEEN :start AND :end ORDER BY abs(posted - :time) LIMIT 1")
    suspend fun other(source: String, start: Long, end: Long, time: Long): InboxEntry?

    @Upsert
    suspend fun save(entry: InboxEntry)

    @Query("UPDATE inbox SET state=:state WHERE token=:key AND state='OPEN'")
    suspend fun finish(key: String, state: String): Int

    @Query("DELETE FROM inbox WHERE posted < :before AND state!='OPEN'")
    suspend fun prune(before: Long)
}

val inboxMigration = object : Migration(2,3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE inbox (token TEXT NOT NULL PRIMARY KEY, source TEXT NOT NULL, posted INTEGER NOT NULL, partner TEXT, state TEXT NOT NULL)")
    }
}

val eventMigration = object : Migration(3,4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE payment_events (fingerprint TEXT NOT NULL PRIMARY KEY, posted INTEGER NOT NULL)")
    }
}
