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
        val inbox by remember { db.inbox().observe() }.collectAsStateWithLifecycle(initialValue = emptyList())
        var showInbox by rememberSaveable { mutableStateOf(false) }
        val owners by remember { db.receiptItemDao().observeOwners() }
            .collectAsStateWithLifecycle(initialValue = emptyList())
        val linked = remember(owners) { owners.toSet() }
        var withoutReceipt by rememberSaveable { mutableStateOf(false) }
        val visible = if (withoutReceipt) transactions.filter {
            it.sources != MANUAL_INCOME && it.uuid !in linked
        } else transactions
        val scope = rememberCoroutineScope()
        var names by remember { mutableStateOf(categories()) }
        var state by remember { mutableStateOf(settings.getString("state", "Sheets не подключены")) }
        var config by rememberSaveable { mutableStateOf(false) }
        var enabled by remember { mutableStateOf(false) }
        var allowed by remember { mutableStateOf(false) }
        var reminders by remember { mutableStateOf(settings.getBoolean(REMINDERS,true)) }
        var quick by remember { mutableStateOf(settings.getBoolean(QUICK,true)) }
        var diagnostics by remember { mutableStateOf("") }
        fun readStatus() {
            val manager = getSystemService(NotificationManager::class.java)
            allowed = manager.areNotificationsEnabled()
            val active = BudgetNotificationListenerService.connected
            diagnostics = buildString {
                append(if (active) "Чтение подключено" else "Нет подключения к уведомлениям")
                if (!allowed) append(" · Показ отключён")
                for (id in listOf("expenses",QUICK,REMINDERS)) {
                    val channel = manager.getNotificationChannel(id)
                    if (channel?.importance == NotificationManager.IMPORTANCE_NONE) append("\nОтключён канал «${channel.name}»")
                }
                fun time(key: String) = settings.getLong(key,0L).takeIf { it > 0 }?.let {
                    android.text.format.DateFormat.format("dd.MM HH:mm",Date(it)).toString()
                } ?: "нет данных"
                append("\nПодключение · " + time("connectedAt"))
                append("\nПоследнее банковское уведомление · " + time("lastBankAt"))
                if (settings.getBoolean("recoveryFailed",false)) append("\nНе удалось проверить шторку при подключении")
                for (name in listOf("Mir Pay","Сбер")) {
                    val last = settings.getString("last_$name",null)
                    val recent = settings.getString(name,"нет событий")
                    append("\n$name · $recent")
                    if (last != null && recent != last) append("\nПоследнее распознавание · $last")
                }
            }
        }
        LifecycleResumeEffect(Unit) {
            readStatus()
            showQuickActions()
            enabled = getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(
                ComponentName(this@MainActivity, BudgetNotificationListenerService::class.java))
            if (enabled && !BudgetNotificationListenerService.connected) {
                runCatching { android.service.notification.NotificationListenerService.requestRebind(
                    ComponentName(this@MainActivity,BudgetNotificationListenerService::class.java)) }
            }
            if (allowed) scope.launch { refreshBudget(false) }
            onPauseOrDispose { }
        }
        DisposableEffect(Unit) {
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, _ ->
                state = prefs.getString("state","Sheets не подключены")
                names = categories()
                readStatus()
            }
            settings.registerOnSharedPreferenceChangeListener(listener)
            onDispose { settings.unregisterOnSharedPreferenceChangeListener(listener) }
        }
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            readStatus()
            if (it) {
                showQuickActions()
                scope.launch { refreshBudget() }
            }
        }
        var manual by rememberSaveable { mutableStateOf(false) }
        var editing by rememberSaveable { mutableStateOf<String?>(null) }
        var deleting by rememberSaveable { mutableStateOf<String?>(null) }
        if (manual) ManualEntry { manual = false }
        transactions.firstOrNull { it.uuid == editing }?.let { tx ->
            ManualEntry(tx) { editing = null }
        }
        transactions.firstOrNull { it.uuid == deleting }?.let { tx ->
            AlertDialog(onDismissRequest={ deleting=null },title={ Text("Удалить операцию?") },
                text={ Text("%.2f ₽ · %s\n".format(tx.amount,tx.merchant ?: tx.category ?: "Без описания") +
                    if (settings.contains("sheet")) "Операция и товары чека будут удалены с телефона и из подключённой таблицы при синхронизации."
                    else "Таблица не подключена. Удаление затронет только этот телефон.") },
                confirmButton={ TextButton(onClick={
                    deleting=null
                    scope.launch {
                        db.transactionDao().queueDeletion(tx.uuid)
                        if (!settings.contains("sheet")) db.transactionDao().finishDeletion(tx.uuid)
                        refreshBudget()
                    }
                }) { Text("Удалить",color=MaterialTheme.colorScheme.error) } },
                dismissButton={ TextButton(onClick={ deleting=null }) { Text("Отмена") } })
        }
        var page by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
        var suggest by remember { mutableStateOf(settings.getBoolean(SUGGESTIONS,true)) }
        fun back() {
            if (page == null) config = false else page = null
        }
        BackHandler(enabled = config) { back() }
        if (config) {
            val current = page
            val navigate: (SettingsPage) -> Unit = { page = it }
            val monitoring = when {
                !enabled -> "Нет доступа к уведомлениям"
                !BudgetNotificationListenerService.connected -> "Служба отключена"
                else -> "Служба подключена"
            }
            val scroll = key(current) { rememberScrollState() }
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(scroll).padding(16.dp),
                verticalArrangement=Arrangement.spacedBy(16.dp)) {
                TextButton(onClick = { back() }) {
                    Text(if (current == null) "← К покупкам" else "← Настройки")
                }
                Text(current?.title ?: "Настройки",style=MaterialTheme.typography.headlineMedium)
                when (current) {
                    null -> {
                        SettingsGroup("Покупки") {
                            SettingsLink(SettingsPage.ENTRY,
                                if (suggest) "Подсказки из истории включены" else "Подсказки отключены",navigate)
                            HorizontalDivider()
                            SettingsLink(SettingsPage.RECEIPTS,when {
                                settings.contains("receiptToken") -> "Ключ сохранён"
                                settings.contains("proxy") -> "Настроен прокси"
                                else -> "Подключить загрузку товаров"
                            },navigate)
                        }
                        SettingsGroup("Автоматизация") {
                            SettingsLink(SettingsPage.ALERTS,when {
                                !allowed -> "Показ уведомлений отключён"
                                reminders -> "Сбор возможных покупок включён"
                                else -> "Сбор возможных покупок отключён"
                            },navigate)
                            HorizontalDivider()
                            SettingsLink(SettingsPage.BACKGROUND,monitoring,navigate)
                        }
                        SettingsGroup("Синхронизация") {
                            SettingsLink(SettingsPage.SHEETS,if (settings.contains("sheet"))
                                state ?: "Таблица подключена" else "Подключить таблицу",navigate)
                        }
                    }
                    SettingsPage.ENTRY -> {
                        SettingsToggle("Подсказки из истории",
                            "Показывать частые расходы и искать по описанию. Нажатие заполнит пустые поля суммы и категории.",suggest) {
                            suggest=it
                            settings.edit().putBoolean(SUGGESTIONS,it).apply()
                        }
                        HorizontalDivider()
                        SettingsToggle("Быстрый ввод в шторке","Кнопки расхода, дохода и QR-чека.",quick) {
                            quick=it
                            settings.edit().putBoolean(QUICK,it).apply()
                            showQuickActions()
                        }
                    }
                    SettingsPage.ALERTS -> {
                        SettingsToggle("Собирать возможные покупки",
                            "Если детали скрыты, уведомления Сбера и Mir Pay попадают в «К разбору». Смахивание оставляет покупку в очереди.",reminders) { value ->
                            reminders=value
                            settings.edit().putBoolean(REMINDERS,value)
                                .putLong("remindersSince",System.currentTimeMillis()).apply()
                            if (!value) {
                                val manager = getSystemService(NotificationManager::class.java)
                                manager.activeNotifications.filter { it.notification.channelId == REMINDERS }
                                    .forEach { manager.cancel(it.tag,it.id) }
                            }
                        }
                        HorizontalDivider()
                        Text("Системные разрешения",style=MaterialTheme.typography.titleMedium)
                        Text(if (enabled) "Чтение разрешено" else "Нет доступа к уведомлениям")
                        OutlinedButton(onClick={ startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) {
                            Text("Доступ к уведомлениям")
                        }
                        Text(if (allowed) "Показ разрешён" else "Показ отключён")
                        OutlinedButton(onClick={ startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE,packageName)) }) { Text("Показ и каналы уведомлений") }
                    }
                    SettingsPage.BACKGROUND -> {
                        FilledTonalButton(onClick={ startActivity(Intent(this@MainActivity, NotificationCheckActivity::class.java)) }) {
                            Text("Проверить уведомления")
                        }
                        OutlinedCard(Modifier.fillMaxWidth()) {
                            Text(diagnostics,Modifier.padding(16.dp),style=MaterialTheme.typography.bodyMedium)
                        }
                        Text("После переподключения проверяем уведомления за последние сутки, если они ещё в шторке. На Xiaomi проверьте фоновый автозапуск и ограничения батареи.")
                        OutlinedButton(onClick={
                            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                android.net.Uri.parse("package:$packageName")))
                        }) { Text("Настройки приложения и батареи") }
                    }
                    SettingsPage.SHEETS -> SheetsSettings()
                    SettingsPage.RECEIPTS -> ReceiptSettings()
                }
            }
            return
        }
        LazyColumn(Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 18.dp)) {
            item {
                Text("WhatBought", style = MaterialTheme.typography.headlineLarge)
                Text(state.orEmpty())
                Button(onClick = { manual = true }, modifier = Modifier.fillMaxWidth()) { Text("+ Добавить операцию") }
                Row {
                    TextButton(onClick = { config = !config }) { Text("Настройки") }
                    TextButton(onClick = {
                        if (settings.contains("sheet")) schedule(this@MainActivity)
                        else { page = SettingsPage.SHEETS; config = true }
                    }) { Text("Синхронизировать") }
                }
                if (enabled && !BudgetNotificationListenerService.connected)
                    Text("Служба не подключена. Покупки могут быть пропущены.",color=MaterialTheme.colorScheme.error)
                if (!enabled) Button(onClick = { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) {
                    Text("Включить чтение уведомлений")
                }
                if (Build.VERSION.SDK_INT >= 33 && !allowed)
                    Button(onClick = { permission.launch(android.Manifest.permission.POST_NOTIFICATIONS) }) {
                        Text("Разрешить быстрые ответы")
                    }

            }
            if (inbox.isNotEmpty()) item {
                OutlinedButton(onClick={ showInbox = !showInbox },modifier=Modifier.fillMaxWidth()) {
                    Text("К разбору · ${inbox.size} " + if (showInbox) "▴" else "▾")
                }
                if (showInbox) Text("Возможные покупки. До подтверждения они не влияют на бюджет и не отправляются в таблицу.")
            }
            if (showInbox) items(inbox,key={ "pending-" + it.token }) { row ->
                fun open(mode: String) {
                    startActivity(Intent(this@MainActivity,QuickEntryActivity::class.java).setAction(mode)
                        .putExtra("prompt",row.token).putExtra("posted",row.posted).putExtra("provider",row.source))
                }
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        val label = if (row.partner == null) row.source else "Сбер и Mir Pay"
                        Text(label + " · " + android.text.format.DateFormat.format("dd.MM.yyyy HH:mm",Date(row.posted)))
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            TextButton(onClick={ open("qr") }) { Text("QR-чек") }
                            TextButton(onClick={ open("expense") }) { Text("Ввести") }
                            TextButton(onClick={ scope.launch { skipReminder(row.token) } }) { Text("Пропустить") }
                        }
                    }
                }
            }
            item {
                Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                    Text("Операции",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                    FilterChip(selected=withoutReceipt,onClick={ withoutReceipt = !withoutReceipt },
                        label={ Text("Без чека") })
                }
                if (visible.isEmpty()) Text(if (withoutReceipt) "Нет расходов без чека" else "Операций пока нет")
            }
            items(visible, key = { it.uuid }) { tx ->
                var lines by remember { mutableStateOf(emptyList<com.example.smartbudget.data.local.entity.ReceiptItemEntity>()) }
                val income = tx.sources == MANUAL_INCOME
                var expanded by remember { mutableStateOf(false) }
                val count = lines.size
                LifecycleResumeEffect(tx.status, tx.uuid in linked) {
                    val job = scope.launch { lines = db.receiptItemDao().getForTransaction(tx.uuid) }
                    onPauseOrDispose { job.cancel() }
                }
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text((if (income) "+%.2f ₽ · %s" else "−%.2f ₽ · %s").format(tx.amount, tx.merchant ?: tx.bankName ?: if (income) "Доход" else "Покупка"), style = MaterialTheme.typography.titleMedium)
                        Text(android.text.format.DateFormat.format("dd.MM.yyyy HH:mm", Date(tx.timestamp)).toString() +
                            if (tx.status == TransactionStatus.SYNCED) " · В таблице" else " · На телефоне")
                        tx.category?.let { Text(it) }
                        Row {
                            TextButton(onClick={ editing=tx.uuid }) { Text("Изменить") }
                            TextButton(onClick={ deleting=tx.uuid }) { Text("Удалить",color=MaterialTheme.colorScheme.error) }
                        }
                        if (expanded) lines.forEach { line ->
                            Text(line.name)
                            Text("${line.quantity} × %.2f ₽   ·   %.2f ₽".format(line.price,line.totalSum),style=MaterialTheme.typography.bodySmall)
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            if (!income && count == 0) TextButton(onClick = {
                                startActivity(Intent(this@MainActivity, ScanActivity::class.java).putExtra("id", tx.uuid))
                            }) { Text("Прикрепить чек") } else if (!income) TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Скрыть чек" else "Товары ($count)") }
                            if (tx.category == null || tx.status == TransactionStatus.SYNC_ERROR)
                                (if (income) incomes() else names).forEach { name ->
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
    private fun SheetsSettings() {
        var sheet by rememberSaveable { mutableStateOf("") }
        var range by rememberSaveable { mutableStateOf("B28:B44") }
        var upgrading by rememberSaveable { mutableStateOf(false) }
        var create by rememberSaveable { mutableStateOf(false) }
        var existing by rememberSaveable { mutableStateOf(false) }
        var connected by remember { mutableStateOf(settings.getString("sheet",null)) }
        var busy by remember { mutableStateOf(false) }
        var note by remember { mutableStateOf("") }
        val scope = rememberCoroutineScope()
        val client = remember { Identity.getAuthorizationClient(this) }
        fun finishAuth(token: String?) {
            if (token.isNullOrEmpty()) {
                busy = false
                note = "Доступ Google не предоставлен"
                return
            }
            busy = true
            note = if (create) "Подготовка шаблона на Google Диске…" else "Проверка таблицы…"
            scope.launch {
                try {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        if (upgrading) upgradeTemplate(token) else connectBudget(token,create,sheet,range)
                    }
                    connected = settings.getString("sheet",null)
                    note = "Таблица подключена"
                    refreshBudget(false)
                } catch (e: Exception) {
                    note = when {
                        e is IllegalArgumentException && e.message?.firstOrNull()?.let { it in 'А'..'Я' } == true -> e.message!!
                        e.message == "HTTP 400" -> "Проверьте вкладки Сводка, Транзакции, Позиции и диапазон категорий"
                        e.message == "HTTP 403" -> "Нет доступа. Проверьте права Google и включение Sheets API и Drive API"
                        e.message == "HTTP 404" -> "Таблица не найдена в этом аккаунте"
                        else -> "Не удалось подключиться. Проверьте сеть и повторите"
                    }
                } finally { busy = false }
            }
        }
        val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
            finishAuth(if (it.resultCode == RESULT_OK) runCatching {
                client.getAuthorizationResultFromIntent(it.data).accessToken
            }.getOrNull() else null)
        }
        fun authorize(newBook: Boolean, upgrade: Boolean = false) {
            upgrading = upgrade
            if (!newBook && runCatching { sheetId(sheet) }.isFailure) {
                note = "Вставьте ссылку Google Таблиц или ID"
                return
            }
            create = newBook
            busy = true
            note = "Вход через Google…"
            client.authorize(googleRequest(newBook)).addOnSuccessListener(this) {
                if (it.hasResolution()) consent.launch(IntentSenderRequest.Builder(it.pendingIntent!!).build())
                else finishAuth(it.accessToken)
            }.addOnFailureListener(this) {
                busy = false
                note = "Не удалось войти. Проверьте Google Play и OAuth приложения"
            }
        }
        if (connected != null) {
            Button(onClick = {
                startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://docs.google.com/spreadsheets/d/$connected/edit")))
            }) { Text("Открыть таблицу") }
            if (settings.getBoolean("created",false) && !settings.getBoolean("monthlyStarts",false)) {
                Text("Обновление создаст копию на Диске и переключит отправку в неё. Переносим значения операций, позиций, плана и категорий. Свои формулы и дополнительные листы останутся в оригинале.")
                Button(enabled = !busy,onClick = { authorize(true,true) }) { Text("Обновить шаблон в копии") }
            } else if (settings.getBoolean("registry",false)) {
                Text("Для переименования измените название в той же строке Сводки и запустите синхронизацию. Для другой категории используйте отдельную строку.")
            }
            TextButton(onClick = {
                if (busy) return@TextButton
                settings.edit().remove("monthlyStarts").remove("registry").remove("sheet").remove("incomeNames").remove("categories").remove("state").remove("created").apply()
                connected = null
                note = "Отправка остановлена. Таблица осталась на Диске"
            }) { Text("Отключить таблицу") }
        } else {
            Text("После подключения будут отправлены ожидающие покупки и позиции. Ранее выгруженная история не переносится.")
            if (!existing) {
                Text("Создадим личную копию WhatBought на вашем Диске. Доступ только к файлам приложения.")
                Button(enabled = !busy,onClick = { authorize(true) }) {
                    Text(if (settings.contains("pendingTemplate")) "Завершить подключение" else "Войти через Google и создать таблицу")
                }
                if (settings.contains("pendingTemplate")) TextButton(enabled = !busy,onClick = {
                    settings.edit().remove("pendingTemplate").apply()
                    note = "Ссылка сброшена. Файл на Диске не удалён"
                }) { Text("Забыть незавершённое подключение") }
            } else {
                Text("Для доступа по ссылке Google запросит права на все таблицы. Используйте копию шаблона с правом редактирования.")
                OutlinedTextField(sheet,{ sheet = it.trim() },enabled = !busy,label = { Text("Ссылка или ID таблицы") },singleLine = true)
                OutlinedTextField(range,{ range = it.trim().uppercase() },enabled = !busy,label = { Text("Категории на листе Сводка") },singleLine = true)
                Button(enabled = !busy,onClick = { authorize(false) }) { Text("Войти через Google и подключить") }
            }
            TextButton(enabled = !busy,onClick = { existing = !existing; note = "" }) {
                Text(if (existing) "Создать новую" else "Подключить существующую таблицу")
            }
        }
        if (note.isNotEmpty()) Text(note,color=MaterialTheme.colorScheme.primary)
    }

    @Composable
    private fun ReceiptSettings() {
        val scope = rememberCoroutineScope()
        var key by remember { mutableStateOf("") }
        var hasKey by remember { mutableStateOf(settings.contains("receiptToken")) }
        Text("QR и личный ключ передаются напрямую на proverkacheka.com. Ключ хранится на этом телефоне в зашифрованном виде.")
        if (hasKey) Text("Ключ сохранён")
        else if (settings.contains("proxy")) Text("Используется ранее настроенный прокси")
        OutlinedTextField(key,{ key = it.trim() },label = { Text(if (hasKey) "Новый ключ" else "API-ключ") },
            singleLine = true,visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password))
        Button(enabled=key.isNotBlank(),onClick = {
            val value = key
            scope.launch {
                val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { saveToken(value) }.isSuccess }
                if (ok) { key = ""; hasKey = true }
                Toast.makeText(this@MainActivity,if (ok) "Ключ сохранён" else "Не удалось сохранить ключ",Toast.LENGTH_LONG).show()
            }
        }) { Text("Сохранить ключ") }
        if (hasKey || settings.contains("proxy")) TextButton(onClick = {
            settings.edit().remove("receiptToken").remove("receiptIv").remove("key").remove("proxy").apply()
            key = ""
            hasKey = false
            Toast.makeText(this@MainActivity,"Настройки чеков удалены",Toast.LENGTH_SHORT).show()
        }) { Text("Удалить ключ и настройки прокси") }
    }
}
