package com.example.smartbudget.data.repository

import com.example.smartbudget.data.local.dao.CategoryDao
import com.example.smartbudget.data.local.entity.CategoryEntity
import com.example.smartbudget.domain.model.Category
import com.example.smartbudget.domain.repository.CategoryRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class CategoryRepositoryImpl @Inject constructor(
    private val categoryDao: CategoryDao
) : CategoryRepository {
    override fun observeCategories(): Flow<List<Category>> =
        categoryDao.observeAll().map { categories -> categories.map(CategoryEntity::toDomain) }

    override suspend fun saveCategories(categories: List<Category>) {
        categoryDao.upsertAll(categories.map(Category::toEntity))
    }
}

private fun CategoryEntity.toDomain() = Category(name, isQuickAction, sortOrder)

private fun Category.toEntity() = CategoryEntity(name, isQuickAction, sortOrder)
