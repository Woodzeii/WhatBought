package com.example.smartbudget.domain.repository

import com.example.smartbudget.domain.model.ReceiptItem
import com.example.smartbudget.domain.model.Transaction
import kotlinx.coroutines.flow.Flow

interface TransactionRepository {
    fun observeActiveUnprocessed(): Flow<List<Transaction>>
    fun observeRecentTransactions(): Flow<List<Transaction>>
    suspend fun findCandidateForEnrichment(
        amount: Double,
        minTimestamp: Long,
        maxTimestamp: Long
    ): List<Transaction>

    suspend fun insert(transaction: Transaction)
    suspend fun saveTransactionWithReceiptItems(
        transaction: Transaction,
        receiptItems: List<ReceiptItem>
    )
    suspend fun update(transaction: Transaction)
    suspend fun getPendingSyncTransactions(): List<Transaction>
    suspend fun <T> withTransaction(block: suspend () -> T): T
}
