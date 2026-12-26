package com.example.smartbudget.domain.parser

import com.example.smartbudget.domain.model.NotificationSource
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotificationParserTest {
    private val mirParser = MirPayNotificationParser()
    private val sberParser = SberbankNotificationParser()

    @Test
    fun mirPayParsesAmountWithKopecksAndTimestamp() {
        val result = requireNotNull(
            mirParser.parse(
                packageName = "com.nspk.mirpay",
                title = "Оплата покупки",
                text = "Сумма 309,95 ₽. 12.12.2026, 15:29. Карта Mir • • • • 9943",
                postTime = 1L
            )
        )

        assertEquals(309.95, result.amount, 0.001)
        assertEquals(timestamp("12.12.2026, 15:29"), result.timestamp)
        assertEquals("9943", result.cardLast4)
        assertEquals(NotificationSource.MIR_PAY, result.source)
    }

    @Test
    fun mirPayParsesWholeAmountAndTokenCard() {
        val result = requireNotNull(
            mirParser.parse(
                packageName = "com.nspk.mirpay",
                title = "Оплата покупки",
                text = "Сумма 42 ₽. 11.12.2026, 22:50. Карта Mir • • • • 9669",
                postTime = 1L
            )
        )

        assertEquals(42.0, result.amount, 0.001)
        assertEquals(timestamp("11.12.2026, 22:50"), result.timestamp)
        assertEquals("9669", result.cardLast4)
    }

    @Test
    fun mirPayFallsBackToNotificationPostTimeForInvalidDate() {
        val result = mirParser.parse(
            packageName = "com.nspk.mirpay",
            title = "Оплата покупки",
            text = "Сумма 42 ₽. 31.02.2026, 22:50. Карта Mir • • 9669",
            postTime = 1234L
        )

        assertEquals(1234L, result?.timestamp)
    }

    @Test
    fun sberbankParsesPurchaseAndSbpMerchant() {
        val purchase = requireNotNull(
            sberParser.parse(
                packageName = "ru.sberbankmobile",
                title = "Покупка Магнит",
                text = "591,92 ₽ — Баланс: 8 975,21 ₽ Счёт карты МИР • • 8402",
                postTime = 100L
            )
        )
        val sbpPurchase = requireNotNull(
            sberParser.parse(
                packageName = "ru.sberbankmobile",
                title = "Покупка по СБП Ispserver",
                text = "200 ₽ — Баланс: 7 033,21 ₽ Счёт карты МИР • • 8402",
                postTime = 200L
            )
        )
        val mastercardPurchase = sberParser.parse(
            packageName = "ru.sberbankmobile",
            title = "Покупка Кофейня",
            text = "42 ₽ — Баланс: 7 033,21 ₽ Счёт карты MC • • 1234",
            postTime = 250L
        )

        assertEquals("Магнит", purchase.merchant)
        assertEquals(591.92, purchase.amount, 0.001)
        assertEquals("8402", purchase.cardLast4)
        assertEquals("СберБанк", purchase.bankName)
        assertEquals(NotificationSource.BANK_APP, purchase.source)

        assertEquals("Ispserver", sbpPurchase.merchant)
        assertEquals(200.0, sbpPurchase.amount, 0.001)
        assertEquals("1234", mastercardPurchase?.cardLast4)
    }

    @Test
    fun sberbankParsesAmountsWithThousandsSeparatorSpaces() {
        val result = requireNotNull(
            sberParser.parse(
                packageName = "ru.sberbankmobile",
                title = "Покупка Магнит",
                text = "1 700 ₽ — Баланс: 7 233,21 ₽ Счёт карты МИР • • 8402",
                postTime = 300L
            )
        )

        assertEquals(1700.0, result.amount, 0.001)
    }

    @Test
    fun sberbankIgnoresTransfers() {
        val result = sberParser.parse(
            packageName = "ru.sberbankmobile",
            title = "Перевод Ozon банк",
            text = "1 700 ₽ — Баланс: 7 233,21 ₽ Счёт карты МИР • • 8402",
            postTime = 300L
        )

        assertNull(result)
    }

    @Test
    fun parserManagerDispatchesByPackage() {
        val manager = NotificationParserManager()

        val result = manager.parse(
            packageName = "ru.sberbankmobile",
            title = "Покупка Магнит",
            text = "591,92 ₽ — Баланс: 8 975,21 ₽ Счёт карты Visa • • 8402",
            postTime = 400L
        )

        assertEquals("Магнит", result?.merchant)
        assertNull(
            manager.parse(
                packageName = "com.unknown.bank",
                title = "Покупка",
                text = "42 ₽",
                postTime = 400L
            )
        )
    }

    private fun timestamp(value: String): Long =
        LocalDateTime.parse(value, DATE_TIME_FORMATTER)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()

    private companion object {
        val DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("dd.MM.uuuu, HH:mm")
    }
}
