package com.example.smartbudget.ui.main

import android.app.NotificationManager
import android.content.*
import android.os.*
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.*
import com.example.smartbudget.service.*
import com.example.smartbudget.worker.*
import com.example.smartbudget.ui.theme.SmartBudgetTheme
import com.example.smartbudget.domain.model.TransactionStatus
import com.google.android.gms.auth.api.identity.Identity
import dagger.hilt.android.AndroidEntryPoint
import java.util.Date
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { SmartBudgetTheme { Home() } }
    }

    @Composable
    private fun Home() {
        val transactions by vm.transactions.collectAsStateWithLifecycle()
        val scope = rememberCoroutineScope()
        var names by remember { mutableStateOf(categories()) }
        var state by remember { mutableStateOf(settings.getString("state", "Sheets не подключены")) }
        var config by rememberSaveable { mutableStateOf(false) }
        var enabled by remember { mutableStateOf(false) }
        LifecycleResumeEffect(Unit) {
            enabled = getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(
                ComponentName(this@MainActivity, BudgetNotificationListenerService::class.java))
            onPauseOrDispose { }
        }
        DisposableEffect(Unit) {
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, _ ->
                state = prefs.getString("state","Sheets не подключены")
                names = categories()
            }
            settings.registerOnSharedPreferenceChangeListener(listener)
            onDispose { settings.unregisterOnSharedPreferenceChangeListener(listener) }
        }
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            if (it) scope.launch { refreshBudget() }
        }
        LazyColumn(Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 18.dp)) {
            item {
                Text("WhatBought", style = MaterialTheme.typography.headlineLarge)
                Text(state.orEmpty())
                Row {
                    TextButton(onClick = { config = !config }) { Text(if (config) "Свернуть" else "Настройки") }
                    TextButton(onClick = {
                        if (settings.contains("sheet")) schedule(this@MainActivity) else config = true
                    }) { Text("Синхронизировать") }
                }
                if (!enabled) Button(onClick = { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) {
                    Text("Включить чтение уведомлений")
                }
                if (Build.VERSION.SDK_INT >= 33 && !getSystemService(NotificationManager::class.java).areNotificationsEnabled())
                    Button(onClick = { permission.launch(android.Manifest.permission.POST_NOTIFICATIONS) }) {
                        Text("Разрешить быстрые ответы")
                    }
                if (config) Config()
            }
            item { Text(if (transactions.isEmpty()) "Покупок пока нет" else "Последние покупки", style = MaterialTheme.typography.titleLarge) }
            items(transactions, key = { it.uuid }) { tx ->
                var count by remember { mutableIntStateOf(0) }
                LifecycleResumeEffect(tx.status) {
                    val job = scope.launch { count = db.receiptItemDao().getForTransaction(tx.uuid).size }
                    onPauseOrDispose { job.cancel() }
                }
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text("%.2f ₽ · %s".format(tx.amount, tx.merchant ?: tx.bankName ?: "Покупка"), style = MaterialTheme.typography.titleMedium)
                        Text(android.text.format.DateFormat.format("dd.MM.yyyy HH:mm", Date(tx.timestamp)).toString() +
                            if (tx.status == TransactionStatus.SYNCED) " · В таблице" else " · На телефоне")
                        tx.category?.let { Text(it) }
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            if (count == 0) TextButton(onClick = {
                                startActivity(Intent(this@MainActivity, ScanActivity::class.java).putExtra("id", tx.uuid))
                            }) { Text("Сканировать QR") } else Text("Позиций: $count")
                            if (tx.category == null || tx.status == TransactionStatus.SYNC_ERROR)
                                names.forEach { name ->
                                    TextButton(onClick = { scope.launch {
                                        db.transactionDao().pick(tx.uuid, name)
                                        refreshBudget()
                                    } }) { Text(name) }
                                }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Config() {
        var sheet by rememberSaveable { mutableStateOf(settings.getString("sheet","")!!) }
        var range by rememberSaveable { mutableStateOf(settings.getString("range","A2:A")!!) }
        var url by remember { mutableStateOf(settings.getString("proxy","")!!) }
        var key by remember { mutableStateOf(settings.getString("key","")!!) }
        val client = remember { Identity.getAuthorizationClient(this) }
        fun info(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
        fun connect() {
            settings.edit().putString("sheet", sheet).putString("range",range)
                .putString("state","Ожидание синхронизации").apply()
            schedule(this)
        }
        val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
            if (it.resultCode == RESULT_OK && runCatching { client.getAuthorizationResultFromIntent(it.data).accessToken }.getOrNull() != null)
                connect() else info("Нет доступа к таблицам")
        }
        Text("Google Sheets · будут отправлены все ожидающие покупки и позиции")
        OutlinedTextField(sheet, { sheet = it.trim().substringAfter("/d/").substringBefore("/").substringBefore("?") }, label = { Text("Ссылка или ID таблицы") }, singleLine = true)
        OutlinedTextField(range, { range = it.trim().uppercase() }, label = { Text("Категории на листе Сводка") }, singleLine = true)
        Button(onClick = {
            if (!sheet.matches(Regex("[a-zA-Z0-9_-]+")) || !range.matches(Regex("[A-Z]+[0-9]+:[A-Z]+[0-9]*")))
                info("Проверьте ID и диапазон, например A2:A")
            else client.authorize(googleRequest()).addOnSuccessListener {
                if (it.hasResolution()) consent.launch(IntentSenderRequest.Builder(it.pendingIntent!!).build())
                else if (it.accessToken != null) connect()
            }.addOnFailureListener { info("Ошибка Google. Проверьте OAuth и аккаунт") }
        }) { Text("Подключить Google Sheets") }
        TextButton(onClick = {
            settings.edit().remove("sheet").remove("categories").remove("state").apply()
        }) { Text("Остановить отправку") }
        Text("Фискальный QR будет передан через ваш прокси в сервис проверки чеков")
        OutlinedTextField(url, { url = it.trim() }, label = { Text("HTTPS-адрес Worker") }, singleLine = true)
        OutlinedTextField(key, { key = it.trim() }, label = { Text("Код доступа к Worker") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
        Button(onClick = {
            if (url.isNotEmpty() && !url.startsWith("https://")) info("Нужен HTTPS")
            else {
                settings.edit().putString("proxy",url).putString("key",key).apply()
                info("Настройки чеков сохранены")
            }
        }) { Text("Сохранить настройки чеков") }
    }
}

