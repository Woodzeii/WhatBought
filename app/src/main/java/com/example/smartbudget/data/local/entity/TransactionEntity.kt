package com.example.smartbudget.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.smartbudget.domain.model.TransactionStatus
import java.util.UUID

@Entity(
    tableName = "transactions",
    indices = [Index(value = ["amount", "timestamp"])]
)
data class TransactionEntity(
    @PrimaryKey
    val uuid: String = UUID.randomUUID().toString(),
    val amount: Double,
    val timestamp: Long,
    val merchant: String? = null,
    val bankName: String? = null,
    val cardLast4: String? = null,
    val category: String? = null,
    val comment: String? = null,
    val sources: String,
    val status: TransactionStatus = TransactionStatus.NEW_UNPROCESSED,
    val notificationId: Int,
    val createdAt: Long = System.currentTimeMillis()
)
