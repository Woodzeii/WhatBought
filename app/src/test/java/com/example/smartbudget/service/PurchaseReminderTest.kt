package com.example.smartbudget.service

import org.junit.Assert.*
import org.junit.Test

class PurchaseReminderTest {
    private val pairs = ReminderPairs()
    private val shown = mutableListOf<String>()
    private fun send(key: String, source: String, time: Long, parsed: Boolean = false) {
        pairs.accept(key,source,time,parsed,{ shown.add(it) },{ shown.remove(it) })
    }

    @Test fun onlyLikelyOrHiddenPayments() {
        assertTrue(possiblePurchase("СберБанк","Содержимое скрыто","СберБанк"))
        assertTrue(possiblePurchase("Mir Pay","а".repeat(48),"Mir Pay"))
        assertTrue(possiblePurchase("Оплата покупки","","Mir Pay"))
        assertFalse(possiblePurchase("СберБанк","Скидка в кафе","СберБанк"))
        assertFalse(possiblePurchase("Перевод","Содержимое скрыто","СберБанк"))
        assertFalse(possiblePurchase("СберБанк","Код входа 1234","СберБанк"))
        assertFalse(possiblePurchase("Покупка отклонена","","СберБанк"))
    }

    @Test fun pairsOnlyOnceAndIgnoresRepeat() {
        send("a","bank",0)
        send("a","bank",100)
        send("b","wallet",500)
        send("c","wallet",1000)
        assertEquals(listOf("a","c"),shown)
    }

    @Test fun parsedPaymentWinsInEitherOrder() {
        send("a","bank",0)
        send("b","wallet",500,true)
        send("c","bank",2000,true)
        send("d","wallet",2100)
        assertTrue(shown.isEmpty())
    }

    @Test fun parsedUpdateWithdrawsPairedPrompt() {
        send("a","bank",0)
        send("b","wallet",500)
        send("b","wallet",500,true)
        assertTrue(shown.isEmpty())
    }

    @Test fun separatePromptsOutsideWindow() {
        send("a","bank",0)
        send("b","wallet",46000)
        assertEquals(listOf("a","b"),shown)
    }
}
