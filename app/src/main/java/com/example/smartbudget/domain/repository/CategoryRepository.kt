package com.example.smartbudget.domain.repository

import com.example.smartbudget.domain.model.Category
import kotlinx.coroutines.flow.Flow

interface CategoryRepository {
    fun observeCategories(): Flow<List<Category>>
    suspend fun saveCategories(categories: List<Category>)
}
