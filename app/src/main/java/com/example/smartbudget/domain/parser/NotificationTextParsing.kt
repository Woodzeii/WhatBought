package com.example.smartbudget.domain.parser

internal fun String.toNotificationAmount(): Double? =
    replace(AMOUNT_WHITESPACE_REGEX, "").replace(',', '.').toDoubleOrNull()

private val AMOUNT_WHITESPACE_REGEX = Regex("[\\s\\u00A0\\u202F]")
