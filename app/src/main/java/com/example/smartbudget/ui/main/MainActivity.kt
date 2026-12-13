package com.example.smartbudget.ui.main

import android.content.ComponentName
import android.content.Intent
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.smartbudget.domain.model.Transaction
import com.example.smartbudget.service.BudgetNotificationListenerService
import com.example.smartbudget.ui.theme.SmartBudgetTheme
import dagger.hilt.android.AndroidEntryPoint
import java.util.Date

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SmartBudgetTheme {
                val transactions by viewModel.transactions.collectAsStateWithLifecycle()
                MainScreen(transactions)
            }
        }
    }
}

@Composable
private fun MainScreen(transactions: List<Transaction>) {
    val context = LocalContext.current
    val listenerComponent = ComponentName(context, BudgetNotificationListenerService::class.java)
        .flattenToString()
    val enabledListeners = Settings.Secure.getString(
        context.contentResolver,
        "enabled_notification_listeners"
    ).orEmpty()
    val isListenerEnabled = enabledListeners.split(':').contains(listenerComponent)

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Умный трекер бюджета", style = MaterialTheme.typography.headlineSmall)
        Text(
            if (isListenerEnabled) "Доступ к уведомлениям включен"
            else "Доступ к уведомлениям не включен"
        )
        Button(onClick = {
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }) {
            Text("Настроить доступ")
        }
        Text("Последние операции", style = MaterialTheme.typography.titleLarge)
        if (transactions.isEmpty()) {
            Text("Новых операций пока нет")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(transactions, key = Transaction::uuid) { transaction ->
                    TransactionCard(transaction)
                }
            }
        }
    }
}

@Composable
private fun TransactionCard(transaction: Transaction) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(transaction.merchant ?: transaction.bankName ?: "Покупка")
                Text(
                    DateFormat.getMediumDateFormat(LocalContext.current)
                        .format(Date(transaction.timestamp))
                )
            }
            Text("%.2f ₽".format(transaction.amount))
        }
    }
}
