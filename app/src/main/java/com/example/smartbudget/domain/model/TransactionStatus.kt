package com.example.smartbudget.domain.model

enum class TransactionStatus {
    NEW_UNPROCESSED,
    CATEGORIZED_READY_TO_SYNC,
    SYNCED,
    SYNC_ERROR
}
