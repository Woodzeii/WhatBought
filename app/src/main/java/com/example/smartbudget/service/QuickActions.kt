package com.example.smartbudget.service

import android.app.*
import android.content.*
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
    val panel = NotificationCompat.Builder(this,QUICK)
        .setSmallIcon(android.R.drawable.ic_menu_add)
        .setOngoing(true).setOnlyAlertOnce(true).setSilent(true).setShowWhen(false)
        .setContentTitle("WhatBought · Добавить операцию")
        .setContentText("Расход, доход или сканирование чека")
        .setContentIntent(open("expense"))
        .addAction(0,"Расход",open("expense"))
        .addAction(0,"Доход",open("income"))
        .addAction(0,"QR-чек",open("qr"))
        .build()
    try { manager.notify(18,panel) } catch (_: SecurityException) { }
}

class QuickRestore : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        context.showQuickActions()
    }
}
