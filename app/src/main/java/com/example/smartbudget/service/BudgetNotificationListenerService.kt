package com.example.smartbudget.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import dagger.hilt.android.AndroidEntryPoint
import com.example.smartbudget.domain.parser.NotificationParserManager
import com.example.smartbudget.domain.usecase.ProcessIncomingNotificationUseCase
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

@AndroidEntryPoint
class BudgetNotificationListenerService : NotificationListenerService() {
    @Inject
    lateinit var notificationParserManager: NotificationParserManager

    @Inject
    lateinit var processIncomingNotification: ProcessIncomingNotificationUseCase

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        super.onNotificationPosted(sbn)
        val extras = sbn.notification.extras
        val event = notificationParserManager.parse(
            packageName = sbn.packageName,
            title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            postTime = sbn.postTime
        ) ?: return
        serviceScope.launch {
            processIncomingNotification(event)
            refreshBudget()
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        super.onNotificationRemoved(sbn)
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
}

