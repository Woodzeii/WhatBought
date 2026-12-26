package com.example.smartbudget.service

import android.app.*
import android.content.*
import android.widget.RemoteViews
import com.example.smartbudget.R
import androidx.core.app.NotificationCompat
import com.example.smartbudget.ui.main.QuickEntryActivity

const val QUICK = "quick_entry"
fun Context.showQuickActions() {
    val manager = getSystemService(NotificationManager::class.java)
    if (!settings.getBoolean(QUICK,true) || !manager.areNotificationsEnabled()) {
        manager.cancel(18)
        return
    }
    val channel = NotificationChannel(QUICK,"Быстрый ввод",NotificationManager.IMPORTANCE_LOW)
    channel.setSound(null,null)
    channel.enableVibration(false)
    manager.createNotificationChannel(channel)
    fun open(mode: String): PendingIntent {
        val intent = Intent(this,QuickEntryActivity::class.java).setAction(mode)
        return PendingIntent.getActivity(this,0,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
    fun controls() = RemoteViews(packageName,R.layout.quick_actions).apply {
        setOnClickPendingIntent(R.id.expense,open("expense"))
        setOnClickPendingIntent(R.id.income,open("income"))
        setOnClickPendingIntent(R.id.qr,open("qr"))
    }
    val panel = NotificationCompat.Builder(this,QUICK)
        .setSmallIcon(R.drawable.ic_bag)
        .setOngoing(true).setOnlyAlertOnce(true).setSilent(true).setShowWhen(false)
        .setContentTitle("WhatBought · Добавить операцию")
        .setContentText("Расход, доход или сканирование чека")
        .setContentIntent(open("expense"))
        .setStyle(NotificationCompat.DecoratedCustomViewStyle())
        .setCustomContentView(controls())
        .setCustomBigContentView(controls())
        .addAction(R.drawable.ic_bag,"Проверить уведомления",PendingIntent.getActivity(
            this,19,Intent(this,com.example.smartbudget.ui.main.NotificationCheckActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        .build()
    try { manager.notify(18,panel) } catch (_: SecurityException) { }
}

class QuickRestore : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        context.showQuickActions()
    }
}
