package com.example.smartbudget.domain.model

data class ReceiptItem(
    val id: Long = 0,
    val transactionUuid: String,
    val name: String,
    val quantity: Double,
    val price: Double,
    val totalSum: Double
)
