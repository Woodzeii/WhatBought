package com.example.smartbudget.service

import android.app.Notification
import android.content.ComponentName
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.example.smartbudget.domain.parser.NotificationParserManager
import com.example.smartbudget.domain.usecase.ProcessIncomingNotificationUseCase
import dagger.hilt.android.AndroidEntryPoint
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val whitespace = Regex("[\\p{Z}\\s\\u00a0\\u202f]+")
internal fun CharSequence.clean() = toString().replace(Regex("[\\u200b-\\u200f\\ufeff\u202a-\u202e\u2066-\u2069]"),"")
    .replace(whitespace," ").trim()

internal fun NotificationParserManager.parsePayment(pkg: String, n: Notification, posted: Long)
    : com.example.smartbudget.domain.model.ParsedNotificationEvent? {
    val data = n.extras ?: return null
    val titles = listOfNotNull(data.getCharSequence(Notification.EXTRA_TITLE),
        data.getCharSequence(Notification.EXTRA_TITLE_BIG)).map { it.clean() }.distinct()
    val content = buildList {
        data.getCharSequence(Notification.EXTRA_TEXT)?.let { add(it.toString()) }
        data.getCharSequence(Notification.EXTRA_INFO_TEXT)?.let { add(it.toString()) }
        data.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.let { add(it.toString()) }
        data.getCharSequence(Notification.EXTRA_BIG_TEXT)?.let { add(it.toString()) }
        data.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.let { add(it.joinToString("\n")) }
        data.getCharSequence(Notification.EXTRA_SUB_TEXT)?.let { add(it.toString()) }
        data.lastMessageText()?.let { add(it.toString()) }
    }
    if ((titles + content).any { excluded.containsMatchIn(it.clean()) }) return null
    val candidates = (titles + content.flatMap { it.lines() }.map { it.clean() })
        .filter { it.isNotBlank() }.distinct()
    for (body in (content + candidates).distinct()) {
        val lines = body.lines().map { it.clean() }.filter { it.isNotBlank() }
        val text = body.clean()
        val normalized = text.replace(Regex("""(?i)(?<=\d) *(?:руб(?:лей|ля)?\.?|р\.|RUB)(?= |$|[.,—])"""), " ₽")
        for (title in candidates.filter { !it.contains("₽") }) parse(pkg,title,normalized,posted)?.let { return it }
        if (pkg == "ru.nspk.mirpay" &&
            normalized.contains(Regex("""(?i)Сумма +[\d ,.]+₽""")) &&
            normalized.contains(Regex("""(?i)Карта +Mir\b""")) &&
            normalized.contains(Regex("""\d{2}\.\d{2}\.\d{4}, *\d{2}:\d{2}""")) &&
            (titles + normalized).none { it.contains(Regex("отмен|возврат|отклон|перевод",RegexOption.IGNORE_CASE)) }) {
            parse(pkg,"Оплата покупки",normalized,posted)?.let { return it }
        }
        if (pkg == "ru.sberbankmobile") {
            val combined = Regex("""^(Покупка .+?) +([0-9][0-9 ,.]*₽.*)$""").matchEntire(normalized)
            if (combined != null) parse(pkg,combined.groupValues[1],combined.groupValues[2],posted)?.let { return it }
        }
        if (lines.size > 1) parse(pkg,lines.first(),lines.drop(1).joinToString(" "),posted)?.let { return it }
    }
    return null
}

@AndroidEntryPoint
class BudgetNotificationListenerService : NotificationListenerService() {
    @Inject lateinit var notificationParserManager: NotificationParserManager
    @Inject lateinit var processIncomingNotification: ProcessIncomingNotificationUseCase
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val diagnostics = NotificationDiagnostics()
    private val reminders = ReminderPairs()
    private val serial = Mutex()
    companion object {
        @Volatile private var current: BudgetNotificationListenerService? = null
        val connected get() = current != null

        fun inspectActive(details: Boolean = false): List<String> {
            val service = current ?: return listOf("Служба отключена. Проверьте доступ к уведомлениям.")
            val active = try { service.activeNotifications } catch (_: SecurityException) { null }
                ?: return listOf("Нет доступа к шторке. Проверьте разрешение и повторите.")
            return previewPayments(active.toList(), service.notificationParserManager, if (details) service.diagnostics else null)
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        current = this
        settings.edit().putBoolean("listenerLive",true).apply()
        showQuickActions()
        // Existing notifications are available for read-only inspection on demand.
        serviceScope.launch { refreshBudget(false) }
    }

    override fun onListenerDisconnected() {
        if (current === this) current = null
        settings.edit().putBoolean("listenerLive",false).apply()
        super.onListenerDisconnected()
        try { requestRebind(ComponentName(this,javaClass)) } catch (_: SecurityException) { }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = accept(sbn)

    private fun accept(sbn: StatusBarNotification) {
        val provider = when (sbn.packageName) {
            "ru.nspk.mirpay" -> "Mir Pay"
            "ru.sberbankmobile" -> "Сбер"
            else -> return
        }
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        diagnostics.record(sbn)
        serviceScope.launch {
            serial.withLock {
                fun report(result: String, recognized: Boolean = false) {
                    val time = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))
                    val editor = settings.edit().putString(provider,"$time · $result")
                    if (recognized) editor.putString("last_$provider","$time · $result")
                    editor.apply()
                }
                try {
                    val event = notificationParserManager.parsePayment(sbn.packageName,sbn.notification,sbn.postTime)
                    try {
                        handleReminder(reminders,sbn,provider,event != null)
                    } catch (_: RuntimeException) {
                        // A blocked notification channel must not interrupt payment processing.
                    }
                    if (event == null) {
                        report(reason(sbn.notification))
                        return@withLock
                    }
                    val seen = getSharedPreferences("payment_events",MODE_PRIVATE)
                    val stamp = if (provider == "Mir Pay") event.timestamp else
                        sbn.notification.`when`.takeIf { it > 0 } ?: sbn.postTime
                    val key = java.util.UUID.nameUUIDFromBytes(
                        "${sbn.key}:$stamp:${event.amount}:${event.cardLast4}".toByteArray()).toString()
                    if (seen.contains(key)) {
                        report("повтор уведомления",true)
                        return@withLock
                    }
                    val manual = db.transactionDao().hasManual(event.amount,
                        event.timestamp-180000,
                        event.timestamp+180000)
                    if (!manual) processIncomingNotification(event)
                    val editor = seen.edit()
                    seen.all.forEach { (k,v) -> if (v is Long && v < midnight(-2)) editor.remove(k) }
                    editor.putLong(key,sbn.postTime).apply()
                    refreshBudget()
                    report(when {
                        manual -> "совпала сумма ручной записи · пропущено"
                        else -> "покупка распознана"
                    },true)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    report("ошибка обработки")
                }
            }
        }
    }

    override fun onDestroy() {
        if (current === this) current = null
        serviceScope.cancel()
        super.onDestroy()
    }
}
