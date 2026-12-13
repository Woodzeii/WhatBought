package com.example.smartbudget.domain.model

data class Transaction(
    val uuid: String,
    val amount: Double,
    val timestamp: Long,
    val merchant: String?,
    val bankName: String?,
    val cardLast4: String?,
    val category: String?,
    val comment: String?,
    val sources: String,
    val status: TransactionStatus,
    val notificationId: Int,
    val createdAt: Long
)
