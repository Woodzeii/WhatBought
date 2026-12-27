package com.example.smartbudget.di

import android.content.Context
import androidx.room.Room
import com.example.smartbudget.data.local.AppDatabase
import com.example.smartbudget.data.local.dao.CategoryDao
import com.example.smartbudget.data.local.dao.ReceiptItemDao
import com.example.smartbudget.data.local.dao.TransactionDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun provideAppDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "smart_budget.db")
            .addMigrations(com.example.smartbudget.data.local.receiptMigration, com.example.smartbudget.data.local.inboxMigration,
                com.example.smartbudget.data.local.eventMigration)
            .build()

    @Provides
    fun provideTransactionDao(database: AppDatabase): TransactionDao =
        database.transactionDao()

    @Provides
    fun provideReceiptItemDao(database: AppDatabase): ReceiptItemDao =
        database.receiptItemDao()

    @Provides
    fun provideCategoryDao(database: AppDatabase): CategoryDao =
        database.categoryDao()
}
