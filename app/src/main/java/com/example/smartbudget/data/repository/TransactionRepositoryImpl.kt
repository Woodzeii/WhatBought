package com.example.smartbudget.data.repository

import androidx.room.withTransaction
import com.example.smartbudget.data.local.AppDatabase
import com.example.smartbudget.data.local.dao.TransactionDao
import com.example.smartbudget.data.local.entity.TransactionEntity
import com.example.smartbudget.data.local.entity.ReceiptItemEntity
import com.example.smartbudget.domain.model.ReceiptItem
import com.example.smartbudget.domain.model.Transaction
import com.example.smartbudget.domain.repository.TransactionRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class TransactionRepositoryImpl @Inject constructor(
    private val database: AppDatabase,
    private val transactionDao: TransactionDao
) : TransactionRepository {
    override fun observeActiveUnprocessed(): Flow<List<Transaction>> =
        transactionDao.observeActiveUnprocessed().map { transactions ->
            transactions.map(TransactionEntity::toDomain)
        }

    override fun observeRecentTransactions(): Flow<List<Transaction>> =
        transactionDao.observeRecentTransactions().map { transactions ->
            transactions.map(TransactionEntity::toDomain)
        }

    override suspend fun findCandidateForEnrichment(
        amount: Double,
        minTimestamp: Long,
        maxTimestamp: Long
    ): List<Transaction> =
        transactionDao.findCandidateForEnrichment(amount, minTimestamp, maxTimestamp)
            .map(TransactionEntity::toDomain)

    override suspend fun insert(transaction: Transaction) {
        transactionDao.insert(transaction.toEntity())
    }

    override suspend fun saveTransactionWithReceiptItems(
        transaction: Transaction,
        receiptItems: List<ReceiptItem>
    ) {
        transactionDao.saveTransactionWithReceiptItems(
            transaction.toEntity(),
            receiptItems.map { it.toEntity(transaction.uuid) }
        )
    }

    override suspend fun update(transaction: Transaction) {
        transactionDao.update(transaction.toEntity())
    }

    override suspend fun getPendingSyncTransactions(): List<Transaction> =
        transactionDao.getPendingSyncTransactions().map(TransactionEntity::toDomain)

    override suspend fun <T> withTransaction(block: suspend () -> T): T =
        database.withTransaction { block() }
}

private fun TransactionEntity.toDomain() = Transaction(
    uuid = uuid,
    amount = amount,
    timestamp = timestamp,
    merchant = merchant,
    bankName = bankName,
    cardLast4 = cardLast4,
    category = category,
    comment = comment,
    sources = sources,
    status = status,
    notificationId = notificationId,
    createdAt = createdAt
)

private fun Transaction.toEntity() = TransactionEntity(
    uuid = uuid,
    amount = amount,
    timestamp = timestamp,
    merchant = merchant,
    bankName = bankName,
    cardLast4 = cardLast4,
    category = category,
    comment = comment,
    sources = sources,
    status = status,
    notificationId = notificationId,
    createdAt = createdAt
)

private fun ReceiptItem.toEntity(transactionUuid: String) = ReceiptItemEntity(
    id = id,
    transactionUuid = transactionUuid,
    name = name,
    quantity = quantity,
    price = price,
    totalSum = totalSum
)
