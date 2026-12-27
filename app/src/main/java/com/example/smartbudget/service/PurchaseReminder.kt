package com.example.smartbudget.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import com.example.smartbudget.R
import com.example.smartbudget.ui.main.QuickEntryActivity
import java.util.UUID
import kotlin.math.abs

const val REMINDERS = "purchase_reminders"
private const val PROMPT_ID = 24
private const val WINDOW = 45_000L

internal fun possiblePurchase(title: String, body: String, appName: String): Boolean {
    val text = "$title $body"
    if (excluded.containsMatchIn(title) || body.lines().any { excluded.containsMatchIn(it.trim()) } ||
        Regex("""(?i)\b(перевод\w*|возврат\w*|отмен\w*|отклон\w*|код\w*|пароль|вход|зачислен\w*|отказ\w*)\b""").containsMatchIn(text)) return false
    if (Regex("""(?i)^(оплата покупки|покупка)\b""").containsMatchIn(title)) return true
    return title.equals(appName, true) && body.none { it.isDigit() } &&
        (body.isBlank() || body.contains("скрыт", true) || body.contains("конфиденциал", true) ||
            body.contains("sensitive", true) || body.length == 48 /* observed HyperOS placeholder */)
}

internal class ReminderPairs {
    private data class Signal(val key: String, val source: String, val time: Long, val parsed: Boolean)
    private val pending = mutableListOf<Signal>()
    private val seen = linkedMapOf<String, Boolean>()
    private val pairedPrompt = mutableMapOf<String, String>()

    // A readable payment supersedes a prompt. Each source can participate in a pair only once.
    fun accept(key: String, source: String, time: Long, parsed: Boolean,
               show: (String) -> Unit, cancel: (String) -> Unit) {
        val prior = seen[key]
        if (prior == true || (prior == false && !parsed)) return
        seen[key] = parsed
        if (seen.size > 256) {
            val oldest = seen.keys.first()
            seen.remove(oldest)
            pairedPrompt.remove(oldest)
        }
        if (prior == false) {
            cancel(pairedPrompt.remove(key) ?: key)
            pending.removeAll { it.key == key }
            return
        }
        pending.removeAll { time - it.time > WINDOW }
        val other = pending.filter { it.source != source && abs(it.time - time) <= WINDOW }
            .minByOrNull { abs(it.time - time) }
        if (other != null) {
            pending.remove(other)
            if (parsed && !other.parsed) cancel(other.key)
            if (!parsed && !other.parsed) pairedPrompt[key] = other.key
            return
        }
        pending.add(Signal(key, source, time, parsed))
        if (!parsed) show(key)
    }
}

internal fun Context.handleReminder(pairs: ReminderPairs, item: StatusBarNotification, source: String, parsed: Boolean) {
    if (!settings.getBoolean(REMINDERS,true)) return
    val manager = getSystemService(NotificationManager::class.java)
    if (!manager.areNotificationsEnabled()) return
    val n = item.notification
    if (!parsed) {
        if (n.flags and Notification.FLAG_ONGOING_EVENT != 0 || System.currentTimeMillis() - item.postTime > 120_000L) return
        val data = n.extras ?: return
        val title = (data.getCharSequence(Notification.EXTRA_TITLE)
            ?: data.getCharSequence(Notification.EXTRA_TITLE_BIG))?.clean().orEmpty()
        val body = listOfNotNull(data.getCharSequence(Notification.EXTRA_TEXT),
            data.getCharSequence(Notification.EXTRA_BIG_TEXT), data.lastMessageText(),
            data.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("\n"))
            .map { it.clean() }.distinct().joinToString("\n")
        val label = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(item.packageName,0)).toString() }
            .getOrDefault(if (source == "Сбер") "СберБанк" else source)
        if (!possiblePurchase(title,body,label)) return
    }
    val stamp = n.`when`.takeIf { it > 0 } ?: item.postTime
    val token = UUID.nameUUIDFromBytes("${item.key}:$stamp".toByteArray()).toString()
    pairs.accept(token,source,item.postTime,parsed,
        { showReminder(it,source,item.postTime) }, { manager.cancel(it,PROMPT_ID) })
}

private fun Context.showReminder(token: String, source: String, posted: Long) {
    val manager = getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(NotificationChannel(REMINDERS,"Возможные покупки",NotificationManager.IMPORTANCE_DEFAULT))
    val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    fun open(mode: String) = PendingIntent.getActivity(this,0,
        Intent(this,QuickEntryActivity::class.java).setAction(mode).addCategory(token)
            .putExtra("posted",posted).putExtra("provider",source).putExtra("prompt",token),flags)
    val skip = PendingIntent.getBroadcast(this,0,Intent(this,SkipReminder::class.java).setAction(token),flags)
    val manual = open("expense")
    val prompt = NotificationCompat.Builder(this,REMINDERS)
        .setSmallIcon(R.drawable.ic_bag).setContentTitle("Была покупка?")
        .setContentText("$source · Что купили и за сколько?")
        .setWhen(posted).setShowWhen(true).setVisibility(NotificationCompat.VISIBILITY_SECRET)
        .setTimeoutAfter(6 * 60 * 60_000L).setContentIntent(manual).setAutoCancel(true)
        .addAction(0,"QR-чек",open("qr")).addAction(0,"Ввести вручную",manual)
        .addAction(0,"Пропустить",skip).build()
    manager.notify(token,PROMPT_ID,prompt)
}

internal fun Context.dismissReminder(token: String) =
    getSystemService(NotificationManager::class.java).cancel(token,PROMPT_ID)

class SkipReminder : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        intent.action?.let { context.dismissReminder(it) }
    }
}
