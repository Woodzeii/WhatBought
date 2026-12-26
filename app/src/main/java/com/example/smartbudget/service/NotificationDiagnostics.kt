package com.example.smartbudget.service

import android.app.Notification
import android.os.Bundle
import android.service.notification.StatusBarNotification

@Suppress("DEPRECATION")
internal fun Bundle.lastMessageText(): CharSequence? =
    (getParcelableArray(Notification.EXTRA_MESSAGES)?.lastOrNull() as? Bundle)?.getCharSequence("text")

internal fun fieldStats(value: CharSequence): String =
    "${value.length} симв. · цифры ${if (value.any { it.isDigit() }) "+" else "−"} · ₽ ${if ('₽' in value) "+" else "−"}"

@Suppress("DEPRECATION")
private fun snapshot(n: Notification): String = try {
    buildString {
        val data = n.extras
        val remote = n.contentView != null || n.bigContentView != null || n.headsUpContentView != null
        val messaging = data?.getString(Notification.EXTRA_TEMPLATE) == Notification.MessagingStyle::class.java.name
        append("RemoteViews ${if (remote) "+" else "−"} · MessagingStyle ${if (messaging) "+" else "−"}")
        if (data == null) {
            append("\nНет extras")
            return@buildString
        }
        // Never print arbitrary keys, object values or message bodies.
        val keys = data.keySet().intersect(setOf(
            Notification.EXTRA_TITLE, Notification.EXTRA_TITLE_BIG, Notification.EXTRA_TEXT,
            Notification.EXTRA_TEXT_LINES, Notification.EXTRA_BIG_TEXT, Notification.EXTRA_MESSAGES,
            Notification.EXTRA_SUB_TEXT, Notification.EXTRA_SUMMARY_TEXT, Notification.EXTRA_INFO_TEXT,
            Notification.EXTRA_TEMPLATE, Notification.EXTRA_HISTORIC_MESSAGES, Notification.EXTRA_CONVERSATION_TITLE
        ))
        for (key in keys.sorted()) {
            val value = data.get(key)
            val name = key.removePrefix("android.")
            when {
                key == Notification.EXTRA_MESSAGES -> {
                    append("\nmessages · ${(value as? Array<*>)?.size ?: 0}")
                    data.lastMessageText()?.let { append("\nПоследнее · ${fieldStats(it)}") }
                }
                value is CharSequence && key != Notification.EXTRA_TEMPLATE ->
                    append("\n$name · ${fieldStats(value)}")
                key == Notification.EXTRA_TEXT_LINES ->
                    data.getCharSequenceArray(key)?.forEachIndexed { i, line ->
                        append("\n$name[$i] · ${fieldStats(line)}")
                    }
                else -> append("\n$name")
            }
        }
        if (data.size() > keys.size) append("\nПрочих полей · ${data.size() - keys.size}")
    }
} catch (_: RuntimeException) {
    "Не удалось прочитать поля"
}

internal class NotificationDiagnostics {
    private val posted = linkedMapOf<Pair<String, Long>, String>()

    fun record(item: StatusBarNotification) {
        val stats = snapshot(item.notification)
        synchronized(posted) {
            posted[item.key to item.postTime] = stats
            if (posted.size > 32) posted.remove(posted.keys.first())
        }
    }

    fun compare(item: StatusBarNotification): String {
        val before = synchronized(posted) { posted[item.key to item.postTime] }
        val now = snapshot(item.notification)
        return when (before) {
            null -> "Нет снимка при получении. Дождитесь нового уведомления.\nСейчас\n$now"
            now -> "При получении и сейчас показатели совпадают\n$now"
            else -> "При получении\n$before\n\nСейчас\n$now"
        }
    }
}
