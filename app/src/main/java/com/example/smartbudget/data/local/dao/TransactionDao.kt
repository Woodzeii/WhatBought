package com.example.smartbudget.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.smartbudget.data.local.entity.ReceiptItemEntity
import com.example.smartbudget.data.local.entity.TransactionEntity
import com.example.smartbudget.domain.model.TransactionStatus
import kotlinx.coroutines.flow.Flow

data class ExpenseExample(val merchant: String, val amount: Double, val category: String?)

@Dao
interface TransactionDao {
    @Query("""
        SELECT merchant, amount, category FROM transactions
        WHERE sources != 'MANUAL_INCOME' AND status != 'DELETE_PENDING'
          AND amount > 0 AND merchant IS NOT NULL AND trim(merchant) != ''
        ORDER BY timestamp DESC, createdAt DESC
    """)
    suspend fun expenseExamples(): List<ExpenseExample>

    @Query("SELECT uuid FROM transactions WHERE sources!='MANUAL_INCOME' AND status!='DELETE_PENDING' AND amount=:amount AND timestamp BETWEEN :start AND :end ORDER BY timestamp DESC LIMIT 1")
    suspend fun similarExpense(amount: Double,start: Long,end: Long): String?

    @Query("SELECT EXISTS(SELECT 1 FROM transactions WHERE sources='MANUAL_EXPENSE' AND status!='DELETE_PENDING' AND amount=:amount AND timestamp BETWEEN :start AND :end)")
    suspend fun hasManual(amount: Double,start: Long,end: Long): Boolean

    @Query("UPDATE transactions SET status='DELETE_PENDING' WHERE uuid=:id")
    suspend fun queueDeletion(id: String)

    @Query("DELETE FROM transactions WHERE uuid=:id AND status='DELETE_PENDING'")
    suspend fun finishDeletion(id: String)

    @Query("UPDATE transactions SET category=:name, status=CASE WHEN status='EDIT_PENDING' THEN status ELSE 'CATEGORIZED_READY_TO_SYNC' END WHERE uuid=:id AND status != 'DELETE_PENDING' AND (category IS NULL OR status='SYNC_ERROR')")
    suspend fun pick(id: String, name: String)

    @Query("UPDATE transactions SET status='CATEGORIZED_READY_TO_SYNC' WHERE createdAt < :start AND status='NEW_UNPROCESSED'")
    suspend fun expire(start: Long)

    @Query("SELECT * FROM transactions WHERE uuid=:id")
    suspend fun lookup(id: String): TransactionEntity?

    @Query("UPDATE transactions SET status='SYNCED' WHERE uuid=:id AND category IS :category AND (SELECT COUNT(*) FROM receipt_items WHERE transactionUuid=:id)=:count")
    suspend fun confirm(id: String, category: String?, count: Int)
    @Query(
        """
        SELECT * FROM transactions
        WHERE status NOT IN ('DELETE_PENDING','EDIT_PENDING') AND sources NOT IN ('MANUAL_INCOME', 'MANUAL_EXPENSE') AND amount = :amount AND timestamp BETWEEN :minTimestamp AND :maxTimestamp
        ORDER BY timestamp DESC
        """
    )
    suspend fun findCandidateForEnrichment(
        amount: Double,
        minTimestamp: Long,
        maxTimestamp: Long
    ): List<TransactionEntity>

    @Query(
        """
        SELECT * FROM transactions
        WHERE status = 'NEW_UNPROCESSED'
        ORDER BY timestamp DESC
        """
    )
    fun observeActiveUnprocessed(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE status != 'DELETE_PENDING' ORDER BY timestamp DESC")
    fun observeRecentTransactions(): Flow<List<TransactionEntity>>

    @Query(
        """
        SELECT * FROM transactions
        WHERE status IN ('CATEGORIZED_READY_TO_SYNC', 'SYNC_ERROR', 'EDIT_PENDING', 'DELETE_PENDING')
        ORDER BY timestamp ASC
        """
    )
    suspend fun getPendingSyncTransactions(): List<TransactionEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(transaction: TransactionEntity)

    @Update
    suspend fun update(transaction: TransactionEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertReceiptItems(items: List<ReceiptItemEntity>)

    @Transaction
    suspend fun saveTransactionWithReceiptItems(
        transaction: TransactionEntity,
        receiptItems: List<ReceiptItemEntity>
    ) {
        insert(transaction)
        if (receiptItems.isNotEmpty()) {
            require(receiptItems.all { it.transactionUuid == transaction.uuid }) {
                "Every receipt item must belong to the transaction being saved."
            }
            insertReceiptItems(receiptItems)
        }
    }

    @Query("UPDATE transactions SET status = :status WHERE uuid = :uuid")
    suspend fun updateStatus(uuid: String, status: TransactionStatus)
}
