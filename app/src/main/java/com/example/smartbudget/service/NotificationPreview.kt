package com.example.smartbudget.service

import android.app.Notification
import android.service.notification.StatusBarNotification
import com.example.smartbudget.domain.parser.NotificationParserManager
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

internal val excluded = Regex("""^(?:перевод|возврат|отмена|отклонено|покупка отклонена)\b""",RegexOption.IGNORE_CASE)

internal fun reason(n: Notification): String {
    val fields = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TITLE_BIG, Notification.EXTRA_TEXT,
        Notification.EXTRA_BIG_TEXT, Notification.EXTRA_SUB_TEXT, Notification.EXTRA_SUMMARY_TEXT,
        Notification.EXTRA_INFO_TEXT).mapNotNull { n.extras?.getCharSequence(it)?.clean() } +
        n.extras?.getCharSequenceArray(Notification.EXTRA_TEXT_LINES).orEmpty().map { it.clean() } +
        listOfNotNull(n.extras?.lastMessageText()?.clean())
    val text = fields.joinToString(" ").trim()
    return when {
        fields.any { it.startsWith("Перевод",true) } -> "Перевод · пропущен"
        fields.any { excluded.containsMatchIn(it) } -> "Отмена или возврат · пропущено"
        text.isBlank() -> "Нет доступного текста"
        text.none { it.isDigit() } -> "В доступном тексте нет цифр. Содержимое может быть скрыто."
        !text.contains("покуп",true) -> "Не найден признак покупки"
        !text.contains("₽") -> "Не найден знак ₽ или формат суммы неизвестен"
        else -> "Не удалось выделить сумму или магазин"
    }
}

internal fun previewPayments(active: List<StatusBarNotification>, parser: NotificationParserManager, diagnostics: NotificationDiagnostics? = null): List<String> {
    val providers = mapOf("ru.nspk.mirpay" to "Mir Pay", "ru.sberbankmobile" to "Сбер")
    val rows = active.filter { it.packageName in providers &&
        it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 }
        .sortedByDescending { it.postTime }
        .map { it to if (diagnostics != null) null else parser.parsePayment(it.packageName,it.notification,it.postTime) }
    val format = DateTimeFormatter.ofPattern("dd.MM · HH:mm").withZone(ZoneId.systemDefault())
    return rows.map { (item,event) ->
        val time = format.format(Instant.ofEpochMilli(event?.timestamp ?: item.postTime))
        val label = providers[item.packageName] + " · " + time + "\n"
        if (diagnostics != null) return@map label + diagnostics.compare(item)
        if (event == null) label + reason(item.notification)
        else buildString {
            append(label)
            append("Распознано · ")
            append(String.format(Locale.forLanguageTag("ru-RU"),"%.2f ₽",event.amount))
            event.merchant?.let { append(" · " + it) }
            event.cardLast4?.let { append(" · •" + it) }
            if (rows.any { (other, payment) -> other.packageName != item.packageName &&
                    payment != null && payment.amount == event.amount &&
                    abs(payment.timestamp - event.timestamp) <= 60000L }) {
                append("\nВозможно, тот же платёж есть у второго источника")
            }
        }
    }.ifEmpty { listOf("В шторке нет отдельных уведомлений Mir Pay или Сбера. Сводки групп пропускаются.") }
}
