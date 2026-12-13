package com.example.smartbudget.data.repository

import com.example.smartbudget.data.local.dao.ReceiptItemDao
import com.example.smartbudget.data.local.entity.ReceiptItemEntity
import com.example.smartbudget.domain.model.ReceiptItem
import com.example.smartbudget.domain.repository.ReceiptItemRepository
import javax.inject.Inject

class ReceiptItemRepositoryImpl @Inject constructor(
    private val receiptItemDao: ReceiptItemDao
) : ReceiptItemRepository {
    override suspend fun getForTransaction(transactionUuid: String): List<ReceiptItem> =
        receiptItemDao.getForTransaction(transactionUuid).map(ReceiptItemEntity::toDomain)

    override suspend fun saveItems(items: List<ReceiptItem>) {
        require(items.all { it.transactionUuid.isNotBlank() }) {
            "Every receipt item must reference a transaction."
        }
        if (items.isNotEmpty()) {
            receiptItemDao.insertAll(items.map(ReceiptItem::toEntity))
        }
    }
}

private fun ReceiptItemEntity.toDomain() = ReceiptItem(
    id = id,
    transactionUuid = transactionUuid,
    name = name,
    quantity = quantity,
    price = price,
    totalSum = totalSum
)

private fun ReceiptItem.toEntity() = ReceiptItemEntity(
    id = id,
    transactionUuid = transactionUuid,
    name = name,
    quantity = quantity,
    price = price,
    totalSum = totalSum
)
