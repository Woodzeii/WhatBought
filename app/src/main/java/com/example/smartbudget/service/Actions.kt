package com.example.smartbudget.service

import android.app.*
import android.content.*
import androidx.core.app.NotificationCompat
import com.example.smartbudget.data.local.AppDatabase
import com.example.smartbudget.ui.main.*
import com.example.smartbudget.worker.schedule
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.time.*
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.*

@EntryPoint
@InstallIn(SingletonComponent::class)
interface Storage { fun db(): AppDatabase }

val Context.db get() = EntryPointAccessors.fromApplication(applicationContext, Storage::class.java).db()
val Context.settings get() = getSharedPreferences("budget", Context.MODE_PRIVATE)
fun Context.categories() = settings.getString("categories", "Еда\nХотелки\nТранспорт")!!.lines().filter { it.isNotBlank() }
fun midnight(offset: Long = 0) = LocalDate.now().plusDays(offset).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
private val lock = Mutex()

suspend fun Context.refreshBudget(enqueue: Boolean = true) = lock.withLock {
    val dao = db.transactionDao()
    dao.expire(midnight())
    if (enqueue) schedule(this)
    val rows = dao.observeActiveUnprocessed().first()
    val manager = getSystemService(NotificationManager::class.java)
    if (rows.isEmpty() || !manager.areNotificationsEnabled()) {
        manager.cancel(17)
        return@withLock
    }
    val channel = NotificationChannel("expenses", "Новые покупки", NotificationManager.IMPORTANCE_LOW)
    channel.setSound(null, null)
    manager.createNotificationChannel(channel)
    val current = rows.first()
    val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    val scan = Intent(this, ScanActivity::class.java).putExtra("id", current.uuid)
    val style = NotificationCompat.InboxStyle()
    rows.take(5).forEach {
        val time = Instant.ofEpochMilli(it.timestamp).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))
        style.addLine("[$time] %.2f ₽".format(it.amount))
    }
    val n = NotificationCompat.Builder(this, "expenses")
        .setSmallIcon(com.example.smartbudget.R.drawable.ic_bag)
        .setSilent(true).setOnlyAlertOnce(true)
        .setVisibility(NotificationCompat.VISIBILITY_SECRET)
        .setTimeoutAfter((midnight(1) - System.currentTimeMillis()).coerceAtLeast(1))
        .setContentTitle("Покупок: ${rows.size} · %.2f ₽".format(rows.sumOf { it.amount }))
        .setContentText("Сканировать QR · %.2f ₽".format(current.amount))
        .setStyle(style.setSummaryText("QR и категория · %.2f ₽".format(current.amount)))
        .setContentIntent(PendingIntent.getActivity(this, current.notificationId, scan, flags))
    categories().take(3).forEachIndexed { index, name ->
        val intent = Intent(this, PickReceiver::class.java).setAction(current.uuid)
            .putExtra("name", name)
        n.addAction(0, name, PendingIntent.getBroadcast(this, index, intent, flags))
    }
    try { manager.notify(17, n.build()) } catch (_: SecurityException) { }
}

class PickReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.action ?: return
        val name = intent.getStringExtra("name") ?: return
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (name in app.categories()) app.db.transactionDao().pick(id, name)
                app.refreshBudget()
            } finally { pending.finish() }
        }
    }
}
