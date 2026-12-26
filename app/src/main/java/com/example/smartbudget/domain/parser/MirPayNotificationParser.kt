package com.example.smartbudget.domain.parser

import com.example.smartbudget.domain.model.NotificationSource
import com.example.smartbudget.domain.model.ParsedNotificationEvent
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.ResolverStyle
import java.util.Locale

class MirPayNotificationParser : NotificationParser {
    override val supportedPackages: Set<String> = setOf(PACKAGE_NAME)

    override fun parse(
        packageName: String,
        title: String?,
        text: String?,
        postTime: Long
    ): ParsedNotificationEvent? {
        if (packageName !in supportedPackages ||
            title?.contains(PURCHASE_TITLE) != true ||
            text == null
        ) {
            return null
        }

        val amount = AMOUNT_REGEX.find(text)?.groupValues?.getOrNull(1)?.toNotificationAmount()
            ?: return null
        val timestamp = parseTimestamp(text, postTime)
        val cardLast4 = CARD_REGEX.find(text)?.groupValues?.getOrNull(1)

        return ParsedNotificationEvent(
            source = NotificationSource.MIR_PAY,
            packageName = packageName,
            amount = amount,
            timestamp = timestamp,
            cardLast4 = cardLast4
        )
    }

    private fun parseTimestamp(text: String, fallback: Long): Long {
        val dateTimeText = DATE_TIME_REGEX.find(text)?.value ?: return fallback
        return try {
            LocalDateTime.parse(dateTimeText, DATE_TIME_FORMATTER)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        } catch (_: DateTimeException) {
            fallback
        }
    }

    private companion object {
        const val PACKAGE_NAME = "com.nspk.mirpay"
        const val PURCHASE_TITLE = "Оплата покупки"
        val AMOUNT_REGEX = Regex(
            """Сумма\s+([0-9][0-9\s\u00A0\u202F]*(?:[,.][0-9]+)?)\s*₽""",
            RegexOption.IGNORE_CASE
        )
        val DATE_TIME_REGEX = Regex("""[0-9]{2}\.[0-9]{2}\.[0-9]{4},\s*[0-9]{2}:[0-9]{2}""")
        val CARD_REGEX = Regex(
            """(?:^|[^A-Za-z])Mir[\s\u00A0\u202F•·.*]+([0-9]{4})(?![0-9])""",
            RegexOption.IGNORE_CASE
        )
        val DATE_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatterBuilder()
            .appendPattern("dd.MM.uuuu, HH:mm")
            .toFormatter(Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT)
    }
}
