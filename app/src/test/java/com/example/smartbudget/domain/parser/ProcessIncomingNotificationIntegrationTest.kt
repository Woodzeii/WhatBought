package com.example.smartbudget.domain.parser

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.example.smartbudget.data.local.AppDatabase
import com.example.smartbudget.data.repository.TransactionRepositoryImpl
import com.example.smartbudget.domain.usecase.ProcessIncomingNotificationUseCase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ProcessIncomingNotificationIntegrationTest {
    private lateinit var database: AppDatabase

    @Before
    fun createDatabase() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
    }

    @After
    fun closeDatabase() {
        database.close()
    }

    @Test
    fun mirPayAndSberbankNotificationsWithDifferentCardNumbersMergeIntoOneRoomRow() =
        runBlocking {
            val parserManager = NotificationParserManager()
            val mirEvent = requireNotNull(
                parserManager.parse(
                    packageName = "com.nspk.mirpay",
                    title = "Оплата покупки",
                    text = "Сумма 591,92 ₽. 12.12.2026, 15:29. Карта Mir • • • • 9669",
                    postTime = 1L
                )
            )
            val bankEvent = requireNotNull(
                parserManager.parse(
                    packageName = "ru.sberbankmobile",
                    title = "Покупка Магнит",
                    text = "591,92 ₽ — Баланс: 8 975,21 ₽ Счёт карты МИР • • 8402",
                    postTime = mirEvent.timestamp + 30_000L
                )
            )

            val repository = TransactionRepositoryImpl(database, database.transactionDao())
            val processNotification = ProcessIncomingNotificationUseCase(repository)
            processNotification(mirEvent)
            processNotification(bankEvent)

            val storedTransactions = database.transactionDao()
                .observeRecentTransactions()
                .first()

            assertEquals(1, storedTransactions.size)
            assertEquals("Магнит", storedTransactions.single().merchant)
            assertEquals("СберБанк", storedTransactions.single().bankName)
            assertEquals("MIR_PAY,BANK_APP", storedTransactions.single().sources)
        }
}
