package com.example.smartbudget.service

import org.junit.Assert.*
import org.junit.Test

class PurchaseReminderTest {
    @Test fun onlyLikelyOrHiddenPayments() {
        assertTrue(possiblePurchase("СберБанк","Содержимое скрыто","СберБанк"))
        assertTrue(possiblePurchase("Mir Pay","а".repeat(48),"Mir Pay"))
        assertTrue(possiblePurchase("Оплата покупки","","Mir Pay"))
        assertFalse(possiblePurchase("СберБанк","Скидка в кафе","СберБанк"))
        assertFalse(possiblePurchase("Перевод","Содержимое скрыто","СберБанк"))
        assertFalse(possiblePurchase("СберБанк","Код входа 1234","СберБанк"))
        assertFalse(possiblePurchase("Покупка отклонена","","СберБанк"))
    }

    @Test fun purchaseTitlesRespectRussianCaseAndPaymentStatus() {
        assertTrue(possiblePurchase("ПОКУПКА", "", "Mir Pay"))
        assertFalse(possiblePurchase("Оплата покупки", "Операция ОТКЛОНЕНА", "Mir Pay"))
        assertFalse(possiblePurchase("Покупка", "Платёж отменён", "Mir Pay"))
    }

    @Test fun recoveryIsLimitedToOneDay() {
        val now = 200_000_000L
        assertTrue(recoverable(now-86_400_000L,now))
        assertFalse(recoverable(now-86_400_001L,now))
        assertFalse(recoverable(now+1,now))
    }

    @Test fun durablePairDoesNotReopen() {
        val bank = com.example.smartbudget.data.local.InboxEntry("a","bank",0)
        val wallet = bank.copy(token="b",source="wallet",posted=500)
        val pair = mergeSignal(bank,wallet)
        assertEquals("b",pair.partner)
        assertEquals(pair,mergeSignal(pair,wallet))
        for (state in listOf("SAVED","SKIPPED","PARSED")) {
            val closed = pair.copy(state=state)
            assertEquals(closed,mergeSignal(closed,bank))
        }
        assertEquals("PARSED",mergeSignal(pair,wallet.copy(state="PARSED")).state)
        assertEquals("PARSED",mergeSignal(wallet.copy(state="PARSED"),bank).state)
    }
}
