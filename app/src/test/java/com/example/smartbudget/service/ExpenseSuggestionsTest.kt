package com.example.smartbudget.service

import com.example.smartbudget.data.local.dao.ExpenseExample
import com.example.smartbudget.ui.main.*
import org.junit.Assert.*
import org.junit.Test

class ExpenseSuggestionsTest {
    @Test fun frequencyAndLatestValues() {
        val recent = ExpenseExample("Проезд",42.5,"Транспорт")
        val other = ExpenseExample("Обед",230.0,null)
        val index = suggestionIndex(listOf(other,recent,ExpenseExample(" проЕЗД ",35.0,null)))
        assertEquals(listOf(recent,other),suggestions(index,""))
        assertEquals("42,5",recent.price())
        assertEquals("230",other.price())
    }

    @Test fun exactThenPrefixThenSubstring() {
        val names = listOf("Зерновой кофе","Кофейня","Кофе","Билёты","Фрукты")
        val index = suggestionIndex(names.map { ExpenseExample(it,50.0,null) })
        assertEquals(listOf("Кофе","Кофейня","Зерновой кофе"),suggestions(index," КОФЕ ").map { it.merchant })
        assertEquals("Билёты",suggestions(index,"биле").single().merchant)
        assertTrue(suggestions(index,"xyz").isEmpty())
        assertEquals(4,suggestions(index,"").size)
    }
}
