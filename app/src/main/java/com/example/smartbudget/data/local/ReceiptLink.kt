package com.example.smartbudget.data.local

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.smartbudget.data.local.entity.TransactionEntity

@Entity(tableName = "receipt_links", indices = [Index(value = ["fingerprint"], unique = true)], foreignKeys = [
    ForeignKey(entity = TransactionEntity::class, parentColumns = ["uuid"],
        childColumns = ["owner"], onDelete = ForeignKey.CASCADE)
])
data class ReceiptLink(@PrimaryKey val owner: String, val fingerprint: String)

@Dao
interface ReceiptLinks {
    @Query("SELECT EXISTS(SELECT 1 FROM receipt_links WHERE fingerprint=:key)")
    suspend fun exists(key: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun claim(link: ReceiptLink): Long
}

val receiptMigration = object : Migration(1,2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE receipt_links (owner TEXT NOT NULL PRIMARY KEY, fingerprint TEXT NOT NULL, FOREIGN KEY(owner) REFERENCES transactions(uuid) ON DELETE CASCADE)")
        db.execSQL("CREATE UNIQUE INDEX index_receipt_links_fingerprint ON receipt_links(fingerprint)")
    }
}
