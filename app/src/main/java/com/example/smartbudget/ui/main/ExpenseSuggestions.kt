package com.example.smartbudget.ui.main

import com.example.smartbudget.data.local.dao.ExpenseExample

internal const val SUGGESTIONS = "expense_suggestions"

private val spaces = Regex("""\s+""")
private fun String.normalized() = trim().lowercase().replace('ё','е').replace(spaces," ")

internal data class Suggestion(val name: String, val latest: ExpenseExample, val count: Int)

// History comes newest first. Keep the latest fare/price even when an older one was more common.
internal fun suggestionIndex(history: List<ExpenseExample>): List<Suggestion> =
    history.groupBy { it.merchant.normalized() }.mapNotNull { (name, rows) ->
        if (name.isBlank()) null else Suggestion(name,rows.first(),rows.size)
    }.sortedByDescending { it.count }

internal fun suggestions(index: List<Suggestion>, description: String): List<ExpenseExample> {
    val query = description.normalized()
    val matches = if (query.isEmpty()) index else {
        val filtered = index.filter { query in it.name }
        filtered.sortedBy { when {
            it.name == query -> 0
            it.name.startsWith(query) -> 1
            else -> 2
        } }
    }
    return matches.take(4).map { it.latest }
}

internal fun ExpenseExample.price(): String =
    java.math.BigDecimal.valueOf(amount).stripTrailingZeros().toPlainString().replace('.',',')
