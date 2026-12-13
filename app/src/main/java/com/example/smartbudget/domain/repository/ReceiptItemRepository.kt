package com.example.smartbudget.domain.repository

import com.example.smartbudget.domain.model.ReceiptItem

interface ReceiptItemRepository {
    suspend fun getForTransaction(transactionUuid: String): List<ReceiptItem>
    suspend fun saveItems(items: List<ReceiptItem>)
}
