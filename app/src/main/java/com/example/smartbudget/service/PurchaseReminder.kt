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
import com.example.smartbudget.data.local.InboxEntry
import androidx.room.withTransaction
import kotlinx.coroutines.*

const val REMINDERS = "purchase_reminders"
private const val PROMPT_ID = 24
private const val WINDOW = 45_000L

private val nonPurchase = Regex(
    """\b(?:(?:перевод|возврат|отмен|отклон|код|зачислен|отказ)[\p{L}\p{N}_]*|пароль|вход)\b""",
    RegexOption.IGNORE_CASE
)
private val purchaseTitle = Regex("""^(?:оплата покупки|покупка)\b""", RegexOption.IGNORE_CASE)

internal fun possiblePurchase(title: String, body: String, appName: String): Boolean {
    if (excluded.containsMatchIn(title) || body.lines().any { excluded.containsMatchIn(it.trim()) } ||
        nonPurchase.containsMatchIn("$title $body")) return false
    if (purchaseTitle.containsMatchIn(title)) return true
    return title.equals(appName, true) && body.none { it.isDigit() } &&
        (body.isBlank() || body.contains("скрыт", true) || body.contains("конфиденциал", true) ||
            body.contains("sensitive", true) || body.length == 48 /* observed HyperOS placeholder */)
}

internal fun mergeSignal(existing: InboxEntry?, incoming: InboxEntry): InboxEntry {
    if (existing == null) return incoming
    val known = incoming.token == existing.token || incoming.token == existing.partner
    return existing.copy(
        partner = if (known) existing.partner else incoming.token,
        state = if (incoming.state == "PARSED" && existing.state == "OPEN") "PARSED" else existing.state
    )
}

internal suspend fun Context.prepareReminder(item: StatusBarNotification, source: String, parsed: Boolean, recovered: Boolean = false): () -> Unit {
    if (!parsed && !settings.getBoolean(REMINDERS,true)) return {}
    val manager = getSystemService(NotificationManager::class.java)
    val n = item.notification
    if (!parsed) {
        if (n.flags and Notification.FLAG_ONGOING_EVENT != 0 || item.postTime < settings.getLong("remindersSince",0L)) return {}
        val data = n.extras ?: return {}
        val title = (data.getCharSequence(Notification.EXTRA_TITLE)
            ?: data.getCharSequence(Notification.EXTRA_TITLE_BIG))?.clean().orEmpty()
        val body = listOfNotNull(data.getCharSequence(Notification.EXTRA_TEXT),
            data.getCharSequence(Notification.EXTRA_BIG_TEXT), data.lastMessageText(),
            data.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("\n"))
            .map { it.clean() }.distinct().joinToString("\n")
        val label = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(item.packageName,0)).toString() }
            .getOrDefault(if (source == "Сбер") "СберБанк" else source)
        if (!possiblePurchase(title,body,label)) return {}
    }
    val stamp = n.`when`.takeIf { it > 0 } ?: item.postTime
    val token = UUID.nameUUIDFromBytes("${item.key}:$stamp".toByteArray()).toString()
    val dao = db.inbox()
    val posted = item.postTime
    val (previous, next) = db.withTransaction {
        dao.prune(midnight(-7))
        val previous = dao.find(token) ?: dao.other(source,posted-WINDOW,posted+WINDOW,posted)
        val next = mergeSignal(previous,InboxEntry(token,source,posted,state=if (parsed) "PARSED" else "OPEN"))
        if (previous != next) dao.save(next)
        previous to next
    }
    // Android side effects must run only after the enclosing Room transaction commits.
    return {
        if (previous == null && !parsed && !recovered && manager.areNotificationsEnabled()) {
            showReminder(token,source,posted)
        } else if (previous?.state == "OPEN" && next.state != "OPEN") dismissReminder(next.token)
    }
}

internal suspend fun Context.skipReminder(token: String) {
    db.inbox().finish(token,"SKIPPED")
    dismissReminder(token)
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
        val token = intent.action ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { context.applicationContext.skipReminder(token) }
            catch (_: Exception) { /* Leave the entry available for retry. */ }
            finally { pending.finish() }
        }
    }
}
