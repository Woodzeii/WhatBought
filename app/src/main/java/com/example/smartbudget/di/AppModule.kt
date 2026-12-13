package com.example.smartbudget.di

import com.example.smartbudget.data.repository.CategoryRepositoryImpl
import com.example.smartbudget.data.repository.ReceiptItemRepositoryImpl
import com.example.smartbudget.data.repository.TransactionRepositoryImpl
import com.example.smartbudget.domain.repository.CategoryRepository
import com.example.smartbudget.domain.repository.ReceiptItemRepository
import com.example.smartbudget.domain.repository.TransactionRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class AppModule {
    @Binds
    abstract fun bindTransactionRepository(
        implementation: TransactionRepositoryImpl
    ): TransactionRepository

    @Binds
    abstract fun bindReceiptItemRepository(
        implementation: ReceiptItemRepositoryImpl
    ): ReceiptItemRepository

    @Binds
    abstract fun bindCategoryRepository(
        implementation: CategoryRepositoryImpl
    ): CategoryRepository
}
