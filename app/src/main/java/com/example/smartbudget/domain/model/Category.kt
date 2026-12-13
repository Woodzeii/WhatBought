package com.example.smartbudget.domain.model

data class Category(
    val name: String,
    val isQuickAction: Boolean,
    val sortOrder: Int
)
