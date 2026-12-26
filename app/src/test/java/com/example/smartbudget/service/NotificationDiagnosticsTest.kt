package com.example.smartbudget.service

import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationDiagnosticsTest {
    @Test fun hidesAmountAndText() {
        assertEquals("9 симв. · цифры + · ₽ +", fieldStats("Тест 42 ₽"))
    }

    @Test fun distinguishesDigitsFromCurrency() {
        assertEquals("4 симв. · цифры + · ₽ −", fieldStats("1234"))
        assertEquals("1 симв. · цифры − · ₽ +", fieldStats("₽"))
        assertEquals("0 симв. · цифры − · ₽ −", fieldStats(""))
    }
}
