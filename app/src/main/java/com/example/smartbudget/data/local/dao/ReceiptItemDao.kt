package com.example.smartbudget.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.smartbudget.data.local.entity.ReceiptItemEntity

@Dao
interface ReceiptItemDao {
    @Query("SELECT DISTINCT transactionUuid FROM receipt_items")
    fun observeOwners(): kotlinx.coroutines.flow.Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(items: List<ReceiptItemEntity>)

    @Query("SELECT * FROM receipt_items WHERE transactionUuid = :transactionUuid ORDER BY id")
    suspend fun getForTransaction(transactionUuid: String): List<ReceiptItemEntity>
}
