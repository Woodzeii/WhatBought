package com.example.smartbudget.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class ParsedNotificationEvent(
    val source: NotificationSource,
    val packageName: String,
    val amount: Double,
    val timestamp: Long,
    val merchant: String? = null,
    val bankName: String? = null,
    val cardLast4: String? = null
)
