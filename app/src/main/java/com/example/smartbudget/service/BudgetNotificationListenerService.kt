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

private val whitespace = Regex("[\\s\\u00a0\\u202f]+")
private fun CharSequence.clean() = toString().replace(Regex("[\\u200b-\\u200f\\ufeff]"),"")
    .replace(whitespace," ").trim()

internal fun NotificationParserManager.parsePayment(pkg: String, n: Notification, posted: Long)
    : com.example.smartbudget.domain.model.ParsedNotificationEvent? {
    val data = n.extras ?: return null
    val titles = listOfNotNull(data.getCharSequence(Notification.EXTRA_TITLE),
        data.getCharSequence(Notification.EXTRA_TITLE_BIG)).map { it.clean() }.distinct()
    val content = buildList {
        data.getCharSequence(Notification.EXTRA_SUB_TEXT)?.let { add(it.toString()) }
        data.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.let { add(it.toString()) }
        data.getCharSequence(Notification.EXTRA_BIG_TEXT)?.let { add(it.toString()) }
        data.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.let { add(it.joinToString("\n")) }
        data.getCharSequence(Notification.EXTRA_TEXT)?.let { add(it.toString()) }
        data.getParcelableArray(Notification.EXTRA_MESSAGES)?.lastOrNull()?.let { message ->
            (message as? android.os.Bundle)?.getCharSequence("text")?.let { add(it.toString()) }
        }
    }
    for (body in (content + titles).distinct()) {
        val lines = body.lines().map { it.clean() }.filter { it.isNotBlank() }
        val text = body.clean()
        val normalized = text.replace(Regex("""(?i)(?<=\d) *(?:руб(?:лей|ля)?\.?|р\.|RUB)(?= |$|[.,—])"""), " ₽")
        for (title in titles) parse(pkg,title,normalized,posted)?.let { return it }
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
    private val serial = Mutex()
    companion object {
        @Volatile var connected = false
            private set
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        connected = true
        settings.edit().putBoolean("listenerLive",true).apply()
        showQuickActions()
        val active = try { activeNotifications.orEmpty() } catch (_: SecurityException) { emptyArray() }
        active.filter { it.postTime >= midnight() }.sortedBy { it.postTime }.forEach { accept(it,true) }
        serviceScope.launch { refreshBudget(false) }
    }

    override fun onListenerDisconnected() {
        connected = false
        settings.edit().putBoolean("listenerLive",false).apply()
        super.onListenerDisconnected()
        try { requestRebind(ComponentName(this,javaClass)) } catch (_: SecurityException) { }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = accept(sbn,false)

    private fun accept(sbn: StatusBarNotification, replay: Boolean) {
        val provider = when (sbn.packageName) {
            "ru.nspk.mirpay" -> "Mir Pay"
            "ru.sberbankmobile" -> "Сбер"
            else -> return
        }
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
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
                    if (event == null) {
                        val extras = sbn.notification.extras
                        val readable = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT,
                            Notification.EXTRA_TITLE_BIG).any { !extras?.getCharSequence(it).isNullOrBlank() }
                        report(if (readable) "формат покупки не распознан" else "нет доступного текста")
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
                    val existing = replay && db.transactionDao()
                        .findCandidateForEnrichment(event.amount,event.timestamp-60000,event.timestamp+60000)
                        .any { event.source.name in it.sources.split(",") &&
                            (event.cardLast4 == null || it.cardLast4 == null || event.cardLast4 == it.cardLast4) }
                    if (!existing && !manual) processIncomingNotification(event)
                    val editor = seen.edit()
                    seen.all.forEach { (k,v) -> if (v is Long && v < midnight(-2)) editor.remove(k) }
                    editor.putLong(key,sbn.postTime).apply()
                    refreshBudget()
                    report(when {
                        existing -> "уже в истории"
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
        connected = false
        serviceScope.cancel()
        super.onDestroy()
    }
}
