package com.example.smartbudget.domain.model

enum class TransactionStatus {
    NEW_UNPROCESSED,
    CATEGORIZED_READY_TO_SYNC,
    SYNCED,
    EDIT_PENDING,
    DELETE_PENDING,
    SYNC_ERROR
}
