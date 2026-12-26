package com.example.smartbudget.domain.parser

import android.app.Application
import android.app.Notification
import com.example.smartbudget.service.parsePayment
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

    @Test
    fun previewTrayTwice() {
        val stamp = java.time.LocalDateTime.of(2026,1,5,12,0)
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        fun entry(pkg:String, title:String, body:String, id:Int): android.service.notification.StatusBarNotification {
            val n = Notification()
            n.extras = android.os.Bundle().apply {
                putCharSequence(Notification.EXTRA_TITLE,title)
                putCharSequence(Notification.EXTRA_TEXT,body)
            }
            return android.service.notification.StatusBarNotification(pkg,pkg,id,null,1000,1,0,n,
                android.os.Process.myUserHandle(),stamp)
        }
        val tray = listOf(
            entry("ru.nspk.mirpay","Оплата покупки","Сумма 123,45 ₽. 05.01.2026, 12:00. Карта Mir • • • • 3210",1),
            entry("ru.sberbankmobile","Покупка Магазин","123,45 ₽ — Баланс: 15 000,00 ₽ Счёт карты МИР • • 4321",2),
            entry("ru.sberbankmobile","Перевод Банк","10 ₽ — Баланс: 14 990,00 ₽",3),
            entry("ru.nspk.mirpay","Mir Pay","Оплата покупки\nСумма 222,33 ₽. 05.01.2026, 11:53. Карта Mir • • • • 4545",4),
            entry("other","Покупка","10 ₽",5)
        )
        repeat(2) {
            val result = com.example.smartbudget.service.previewPayments(tray,NotificationParserManager())
            assertEquals(4,result.size)
            assertEquals(2,result.count { "123,45" in it && "Возможно" in it })
            assertEquals(true,result[1].contains("Магазин"))
            assertEquals(true,result[2].contains("Перевод"))
            assertEquals(true,result[3].contains("222,33"))
        }
    }

    @Before
    fun createDatabase() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
    }

    @Test
    fun midnightAndLateCategoryKeepPendingChanges() = runBlocking {
        val dao = database.transactionDao()
        val tx = com.example.smartbudget.data.local.entity.TransactionEntity(
            amount = 25.0, timestamp = 50L, createdAt = 50L, sources = "MIR_PAY", notificationId = 1
        )
        dao.insert(tx)
        dao.expire(50L)
        assertEquals(0, dao.getPendingSyncTransactions().size)
        dao.expire(51L)
        assertEquals(tx.uuid, dao.getPendingSyncTransactions().single().uuid)
        dao.pick(tx.uuid, "Еда")
        dao.pick(tx.uuid, "Транспорт")
        dao.confirm(tx.uuid, null, 0)
        assertEquals("Еда", dao.getPendingSyncTransactions().single().category)
        dao.confirm(tx.uuid, "Еда", 0)
        assertEquals(0, dao.getPendingSyncTransactions().size)
    }

    @Test
    fun checkQrAmountAndRejectRefund() {
        val qr = "t=20260101T1930&s=62.41&fn=123&i=123&fp=123&n="
        assertEquals(6241L, com.example.smartbudget.ui.main.fiscalAmount(qr + "1"))
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            com.example.smartbudget.ui.main.fiscalAmount(qr + "2")
        }
    }

    @Test
    fun budgetUrlAndProviderReply() {
        val id = "abcdefghijklmnopqrstuvwxyz_12345"
        assertEquals(id, com.example.smartbudget.worker.sheetId("https://docs.google.com/spreadsheets/d/$id/edit#gid=1"))
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            com.example.smartbudget.worker.sheetId("https://example.org/d/$id")
        }
        val response = org.json.JSONObject("""{"code":1,"data":{"json":{"totalSum":1200,"items":[{"name":"Хлеб"}]}}}""")
        val receipt = com.example.smartbudget.ui.main.parseCheck(response)
        assertEquals(1200,receipt.getInt("totalSum"))
        assertEquals("Хлеб",receipt.getJSONArray("items").getJSONObject(0).getString("name"))
        org.junit.Assert.assertThrows(com.example.smartbudget.ui.main.ReceiptFailure::class.java) {
            com.example.smartbudget.ui.main.parseCheck(org.json.JSONObject().put("code",0))
        }
    }

    @Test
    fun renamedCategoryKeepsSlotAndCannotBeReusedElsewhere() {
        val history = mapOf("еда" to 1, "досуг" to 3)
        val changes = com.example.smartbudget.worker.additions(listOf("Продукты", "", "Досуг"),history)
        assertEquals(mapOf("Продукты" to 1), changes)
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            com.example.smartbudget.worker.additions(listOf("Продукты", "Еда"),history)
        }
    }

    @Test
    fun monthlyBlocksDoNotOverlapAndPreserveYearBoundaries() {
        val starts = (0..311).map { com.example.smartbudget.worker.planRow(it) }
        assertEquals(312, starts.distinct().size)
        assertEquals(6848, starts[82])
        assertEquals(6, starts[83])
        assertEquals(28, starts[84])
        assertEquals(22, starts.sorted().zipWithNext().minOf { it.second - it.first })
    }

    @Test
    fun manualOperationsUseSeparateColumnsAndNeverMergeWithBankAlerts() = runBlocking {
        assertEquals(1234.56,com.example.smartbudget.ui.main.manualAmount("1 234,56")!!,0.001)
        for (invalid in listOf("-5","0","2,123","1.2.3")) {
            org.junit.Assert.assertNull(com.example.smartbudget.ui.main.manualAmount(invalid))
        }
        for (income in listOf(false,true)) {
            val row = com.example.smartbudget.worker.syncRow(income,"2026-12-01",50.0,"Test","Other","unique")
            val offset = if (income) 5 else 0
            assertEquals(50.0,row.getDouble(offset+1),0.001)
            assertEquals("Other",row.getString(offset+3))
            assertEquals("unique",row.getString(13))
            org.junit.Assert.assertTrue(row.isNull(if (income) 0 else 5))
            database.transactionDao().insert(com.example.smartbudget.data.local.entity.TransactionEntity(
                amount=50.0,timestamp=100L,sources=if (income) "MANUAL_INCOME" else "MANUAL_EXPENSE",notificationId=1))
        }
        assertEquals(0,database.transactionDao().findCandidateForEnrichment(50.0,0L,200L).size)
    }

    @Test
    fun receiptFieldsAndDeletionTargets() {
        val raw = "t=20261231T235959&s=240.10&fn=123&i=123&fp=123&n=1"
        assertEquals(24010L,com.example.smartbudget.ui.main.fiscalAmount(raw))
        val expected = java.time.LocalDateTime.of(2026,12,31,23,59,59).atZone(java.time.ZoneId.systemDefault())
        assertEquals(expected.toInstant().toEpochMilli(),com.example.smartbudget.ui.main.fiscalTime(raw))
        assertEquals(expected.withSecond(0).toInstant().toEpochMilli(),
            com.example.smartbudget.ui.main.fiscalTime(raw.replace("235959","2359")))
        val rows = List(4) { org.json.JSONArray() } + org.json.JSONArray().put("tx")
        val items = listOf("UUID","tx","other","tx").map { org.json.JSONArray().put(it) }
        assertEquals(listOf("'Транзакции'!B5:E5","'Транзакции'!O5","'Позиции'!A2:E2","'Позиции'!A4:E4"),
            com.example.smartbudget.worker.deletionRanges("tx",false,rows,items))
        assertEquals("'Транзакции'!G5:J5",com.example.smartbudget.worker.operationRange(5,true))
        assertEquals(emptyList<String>(),com.example.smartbudget.worker.deletionRanges("missing",false,rows,items))
    }

    @Test
    fun editedPurchaseAndReceiptStayQueuedUntilDeletionIsConfirmed() = runBlocking {
        val dao = database.transactionDao()
        val tx = com.example.smartbudget.data.local.entity.TransactionEntity(
            amount=45.0,timestamp=100L,sources="MANUAL_EXPENSE",notificationId=1)
        val item = com.example.smartbudget.data.local.entity.ReceiptItemEntity(
            transactionUuid=tx.uuid,name="Хлеб",quantity=1.0,price=45.0,totalSum=45.0)
        dao.saveTransactionWithReceiptItems(tx,listOf(item))
        dao.update(tx.copy(merchant="Магазин",status=com.example.smartbudget.domain.model.TransactionStatus.EDIT_PENDING))
        assertEquals("Магазин",dao.getPendingSyncTransactions().single().merchant)
        dao.queueDeletion(tx.uuid)
        dao.pick(tx.uuid,"Еда")
        assertEquals(0,dao.observeRecentTransactions().first().size)
        assertEquals("DELETE_PENDING",dao.getPendingSyncTransactions().single().status.name)
        dao.finishDeletion(tx.uuid)
        assertEquals(0,database.receiptItemDao().getForTransaction(tx.uuid).size)
        org.junit.Assert.assertNull(dao.lookup(tx.uuid))
    }

    @Test
    fun expandedSberAndMirPayProduceTwoPurchasesForThreeNotifications() = runBlocking {
        val parser = NotificationParserManager()
        val useCase = ProcessIncomingNotificationUseCase(TransactionRepositoryImpl(database,database.transactionDao()))
        val stamp = java.time.LocalDateTime.of(2026,12,26,18,23).atZone(java.time.ZoneId.systemDefault())
            .toInstant().toEpochMilli()
        val sber = Notification().apply {
            extras = android.os.Bundle().apply {
                putCharSequence(Notification.EXTRA_TITLE_BIG,"Покупка\u00a0Магазин")
                putCharSequence(Notification.EXTRA_BIG_TEXT,"250,99\u202f₽ — Баланс: 1 800,00 ₽\nСчёт карты МИР •• 1234")
            }
        }
        val mir = Notification().apply {
            extras = android.os.Bundle().apply {
                putCharSequence(Notification.EXTRA_TITLE,"Оплата покупки")
                putCharSequenceArray(Notification.EXTRA_TEXT_LINES,arrayOf<CharSequence>(
                    "Сумма 250,99 ₽. 26.12.2026, 18:23.","Карта Mir • • • • 4321"))
            }
        }
        useCase(requireNotNull(parser.parsePayment("ru.sberbankmobile",sber,stamp+15000)))
        useCase(requireNotNull(parser.parsePayment("ru.nspk.mirpay",mir,stamp)))
        mir.extras.remove(Notification.EXTRA_TEXT_LINES)
        mir.extras.putCharSequence(Notification.EXTRA_TEXT,"Сумма 100,10 ₽. 26.12.2026, 18:16.")
        useCase(requireNotNull(parser.parsePayment("ru.nspk.mirpay",mir,stamp-420000)))
        val rows = database.transactionDao().observeActiveUnprocessed().first()
        assertEquals(2,rows.size)
        assertEquals("Магазин",rows.first().merchant)
        assertEquals(250.99,rows.first().amount,0.001)
        org.junit.Assert.assertNull(parser.parsePayment("not.a.bank",mir,stamp))
    }

    @Test
    fun compactPaymentFormatsAndManualMatches() = runBlocking {
        val parser = NotificationParserManager()
        val push = Notification().apply {
            extras = android.os.Bundle().apply {
                putCharSequence(Notification.EXTRA_TITLE,"СберБанк")
                putCharSequence(Notification.EXTRA_TEXT,"Покупка Магазин 123,45 руб. — Баланс: 500 ₽")
            }
        }
        val sber = requireNotNull(parser.parsePayment("ru.sberbankmobile",push,100))
        assertEquals(123.45,sber.amount,0.001)
        push.extras.putCharSequence(Notification.EXTRA_TITLE,"Mir Pay")
        push.extras.putCharSequence(Notification.EXTRA_TEXT,"Сумма 123,45 ₽. 26.12.2026, 18:23. Карта Mir •• 1234")
        assertEquals(123.45,requireNotNull(parser.parsePayment("ru.nspk.mirpay",push,100)).amount,0.001)
        push.extras.putCharSequence(Notification.EXTRA_TITLE,"Возврат")
        org.junit.Assert.assertNull(parser.parsePayment("ru.nspk.mirpay",push,100))
        val dao = database.transactionDao()
        dao.insert(com.example.smartbudget.data.local.entity.TransactionEntity(
            amount=123.45,timestamp=100L,sources="MANUAL_EXPENSE",notificationId=9))
        org.junit.Assert.assertTrue(dao.hasManual(123.45,0,200))
        org.junit.Assert.assertFalse(dao.hasManual(123.45,201,300))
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
                    packageName = "ru.nspk.mirpay",
                    title = "Оплата покупки",
                    text = "Сумма 591,92 ₽. 12.12.2026, 15:29. Карта Mir • • • • 3210",
                    postTime = 1L
                )
            )
            val bankEvent = requireNotNull(
                parserManager.parse(
                    packageName = "ru.sberbankmobile",
                    title = "Покупка Магнит",
                    text = "591,92 ₽ — Баланс: 8 975,21 ₽ Счёт карты МИР • • 4321",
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
