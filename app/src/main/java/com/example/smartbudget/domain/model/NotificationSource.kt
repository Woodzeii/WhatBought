package com.example.smartbudget.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class NotificationSource {
    MIR_PAY,
    BANK_APP
}
