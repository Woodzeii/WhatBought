package com.example.smartbudget.ui.main

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.smartbudget.service.BudgetNotificationListenerService
import com.example.smartbudget.ui.theme.SmartBudgetTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class NotificationCheckActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            SmartBudgetTheme {
                var attempt by remember { mutableIntStateOf(0) }
                var results by remember { mutableStateOf<List<String>?>(null) }
                LaunchedEffect(attempt) {
                    results = withContext(Dispatchers.IO) {
                        try { BudgetNotificationListenerService.inspectActive() }
                        catch (_: RuntimeException) { listOf("Не удалось прочитать шторку. Повторите проверку.") }
                    }
                }
                Surface(Modifier.fillMaxSize()) {
                    LazyColumn(Modifier.systemBarsPadding().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        item {
                            TextButton(onClick = { finish() }) { Text("← Назад") }
                            Text("Проверка уведомлений",style=MaterialTheme.typography.headlineSmall)
                            Text("Только просмотр. Операции не добавляются, данные в таблицу не отправляются.")
                            Button(enabled=results != null,onClick={ results=null; attempt++ }) {
                                Text("Проверить ещё раз")
                            }
                        }
                        if (results == null) item { CircularProgressIndicator() }
                        items(results.orEmpty()) { line ->
                            Card(Modifier.fillMaxWidth()) { Text(line,Modifier.padding(16.dp)) }
                        }
                    }
                }
            }
        }
    }
}
