package com.example.smartbudget.service

import com.example.smartbudget.ui.main.receiptKey
import org.junit.Assert.*
import org.junit.Test

class ReceiptIdentityTest {
    @Test fun fiscalIdentityIgnoresPresentation() {
        val raw = "t=20260101T1122&s=10.00&fn=123&i=4&fp=5&n=1"
        assertEquals(receiptKey(raw),receiptKey("n=1&fp=05&i=4&fn=123&s=10&t=20260101T1122"))
        assertNotEquals(receiptKey(raw),receiptKey(raw.replace("i=4","i=6")))
    }
}
