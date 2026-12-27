package com.example.smartbudget.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.example.smartbudget.data.local.converter.DatabaseConverters
import com.example.smartbudget.data.local.dao.CategoryDao
import com.example.smartbudget.data.local.dao.ReceiptItemDao
import com.example.smartbudget.data.local.dao.TransactionDao
import com.example.smartbudget.data.local.entity.CategoryEntity
import com.example.smartbudget.data.local.entity.ReceiptItemEntity
import com.example.smartbudget.data.local.entity.TransactionEntity

@Database(
    entities = [TransactionEntity::class, ReceiptItemEntity::class, CategoryEntity::class, ReceiptLink::class, InboxEntry::class, PaymentEvent::class],
    version = 4,
    exportSchema = true
)
@TypeConverters(DatabaseConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun receiptLinks(): ReceiptLinks
    abstract fun inbox(): InboxDao
    abstract fun transactionDao(): TransactionDao
    abstract fun receiptItemDao(): ReceiptItemDao
    abstract fun categoryDao(): CategoryDao
}
