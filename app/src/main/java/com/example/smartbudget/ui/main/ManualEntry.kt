package com.example.smartbudget.ui.main

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.smartbudget.data.local.entity.TransactionEntity
import com.example.smartbudget.domain.model.TransactionStatus
import com.example.smartbudget.service.*
import androidx.room.withTransaction
import com.example.smartbudget.domain.model.Transaction
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.tasks.await
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.launch

const val MANUAL_INCOME = "MANUAL_INCOME"
private class AlreadyHandled : Exception()
private class SimilarExpense(val signature: String) : Exception()

fun manualAmount(value: String): Double? {
    val normalized = value.trim().replace(" ","").replace("\u00a0","").replace(',','.')
    if (!normalized.matches(Regex("[0-9]{1,10}([.][0-9]{1,2})?"))) return null
    return normalized.toDoubleOrNull()?.takeIf { it > 0 }
}

fun Context.incomes() = settings.getString("incomeNames",null)?.lines()?.filter { it.isNotBlank() }
    ?.takeIf { it.isNotEmpty() } ?: listOf("Зарплата","Стипендия","Подработка","Кешбэк","Подарки","Проценты","Прочие доходы")

@Composable
fun ManualEntry(edit: Transaction? = null, initialMode: String? = null,
                posted: Long? = null, provider: String? = null, prompt: String? = null, close: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var income by rememberSaveable { mutableStateOf(edit?.sources == MANUAL_INCOME || initialMode == "income") }
    var qr by rememberSaveable { mutableStateOf<String?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current
    var amount by rememberSaveable { mutableStateOf(edit?.amount?.let { "%.2f".format(java.util.Locale.US,it) }.orEmpty()) }
    var description by rememberSaveable { mutableStateOf(edit?.merchant.orEmpty()) }
    var category by rememberSaveable { mutableStateOf<String?>(edit?.category) }
    var menu by remember { mutableStateOf(false) }
    var confirmedMatch by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var timestamp by rememberSaveable { mutableLongStateOf(edit?.timestamp ?: posted ?: System.currentTimeMillis()) }
    val time = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault())
    val id = edit?.uuid ?: rememberSaveable { UUID.randomUUID().toString() }
    val names = if (income) ctx.incomes() else ctx.categories()
    val suggest = edit == null && ctx.settings.getBoolean(SUGGESTIONS,true)
    var index by remember { mutableStateOf(emptyList<Suggestion>()) }
    var picked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(suggest,income,qr) {
        if (suggest && !income && qr == null && index.isEmpty()) {
            index = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                suggestionIndex(ctx.db.transactionDao().expenseExamples())
            }
        }
    }
    fun scanReceipt() {
        keyboard?.hide()
        saving=true
        error=""
        scope.launch {
            try {
                val raw = GmsBarcodeScanning.getClient(ctx).startScan().await().rawValue!!
                val cents = fiscalAmount(raw)
                timestamp = fiscalTime(raw)
                amount = java.math.BigDecimal.valueOf(cents,2).toPlainString()
                qr=raw
            } catch (_: Exception) {
                error="Сканирование отменено или QR не распознан"
            } finally { saving=false }
        }
    }
    var autoScan by rememberSaveable { mutableStateOf(initialMode == "qr") }
    LaunchedEffect(Unit) {
        if (autoScan) {
            autoScan = false
            scanReceipt()
        }
    }
    if (menu) {
        val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.48f).dp
        AlertDialog(onDismissRequest={ menu=false },title={ Text("Категория") },
            text={
                Column(Modifier.fillMaxWidth().heightIn(max=maxHeight).verticalScroll(rememberScrollState())) {
                    for (name in listOf<String?>(null) + names) {
                        TextButton(onClick={ category=name; menu=false },modifier=Modifier.fillMaxWidth()) {
                            Text((if (category == name) "✓  " else "") + (name ?: "Без категории"),modifier=Modifier.fillMaxWidth())
                        }
                    }
                }
            },
            confirmButton={ TextButton(onClick={ menu=false }) { Text("Закрыть") } })
        return
    }
    AlertDialog(
        onDismissRequest = { if (!saving) close() },
        title = { Text(if (posted != null) "Добавить покупку" else if (edit == null) "Новая операция" else "Изменить операцию") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                if (posted != null) {
                    Text(if (qr == null) "$provider · Расход" else "Чек отсканирован · Сумма и время из QR")
                } else Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    listOf(false,true).forEach { kind ->
                        FilterChip(enabled = edit == null && !saving,selected = income == kind,onClick = {
                            if (kind != income) { income = kind; category = null; qr = null; picked=false }
                        },label = { Text(if (kind) "Доход" else "Расход") })
                    }
                }
                OutlinedTextField(description,{
                    description=it.take(250)
                    picked=false
                    confirmedMatch=null
                },singleLine=true,enabled=!saving,modifier=Modifier.fillMaxWidth(),
                    label={ Text(if (income || edit != null || qr != null) "Описание" else "Что купили?") },
                    placeholder={ Text("Необязательно") })
                if (suggest && !income && qr == null && !picked && !saving) {
                    val options = remember(index,description) { suggestions(index,description) }
                    if (options.isNotEmpty()) {
                        Text(if (description.isBlank()) "Часто и недавно" else "Из истории расходов",
                            style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
                        Row(Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            options.forEach { option ->
                                val validCategory = names.firstOrNull { it.equals(option.category,true) }
                                AssistChip(onClick={
                                    description=option.merchant.trim().take(250)
                                    if (amount.isBlank()) amount=option.price()
                                    if (category == null) category=validCategory
                                    confirmedMatch=null
                                    error=""
                                    picked=true
                                    keyboard?.hide()
                                },label={
                                    Column(Modifier.widthIn(max=200.dp).padding(vertical=4.dp)) {
                                        Text(option.merchant.trim(),maxLines=1,
                                            overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                        val details = listOfNotNull(
                                            if (amount.isBlank()) option.price() + " ₽" else null,
                                            validCategory.takeIf { category == null }
                                        )
                                        if (details.isNotEmpty()) Text(details.joinToString(" · "),
                                            style=MaterialTheme.typography.bodySmall,maxLines=1,
                                            overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                    }
                                })
                            }
                        }
                    }
                }
                OutlinedTextField(amount,{ amount=it; error=""; confirmedMatch=null },
                    readOnly=qr!=null,enabled=!saving,singleLine=true,modifier=Modifier.fillMaxWidth(),
                    label={ Text("Сумма, ₽") },keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
                OutlinedButton(onClick={ keyboard?.hide(); menu=true },modifier=Modifier.fillMaxWidth()) {
                    Text(category ?: "Выбрать категорию ▾")
                }
                if (!income && edit == null) {
                    if (qr == null) OutlinedButton(enabled=!saving,modifier=Modifier.fillMaxWidth(),onClick={
                        scanReceipt()
                    }) { Text("Сканировать чек") }
                    else TextButton(enabled=!saving,onClick={ qr=null; error="" }) {
                        Text("Убрать чек и оставить сумму")
                    }
                }
                Row {
                    TextButton(onClick = {
                        DatePickerDialog(ctx,{ _,year,month,day ->
                            timestamp = time.with(LocalDate.of(year,month+1,day)).toInstant().toEpochMilli()
                        },time.year,time.monthValue-1,time.dayOfMonth).show()
                    }) { Text(time.format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))) }
                    TextButton(onClick = {
                        TimePickerDialog(ctx,{ _,hour,minute ->
                            timestamp = time.withHour(hour).withMinute(minute).withSecond(0).toInstant().toEpochMilli()
                        },time.hour,time.minute,true).show()
                    }) { Text(time.format(DateTimeFormatter.ofPattern("HH:mm"))) }
                }
                if (!income && edit == null && qr == null) {
                    Text("Чек можно прикрепить позже в разделе «Операции» → «Без чека».",
                        style=MaterialTheme.typography.bodySmall)
                }
                if (error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(enabled=!saving,onClick={
                if (saving) return@Button
                val sum = manualAmount(amount)
                if (sum == null) error="Введите положительную сумму, например 125,50"
                else if (time.year !in 2020..2045) error="Выберите год с 2020 по 2045"
                else {
                    saving=true
                    val entry = TransactionEntity(uuid=id,amount=sum,timestamp=timestamp,
                        merchant=description.trim().ifBlank { null },category=category,
                        sources=if (income) MANUAL_INCOME else "MANUAL_EXPENSE",
                        status=TransactionStatus.CATEGORIZED_READY_TO_SYNC,notificationId=id.hashCode())
                    scope.launch {
                        try {
                            val raw = qr
                            val dao = ctx.db.transactionDao()
                            if (edit == null) {
                                if (prompt != null && ctx.db.inbox().find(prompt)?.state != "OPEN")
                                    throw AlreadyHandled()
                                val items = raw?.let { ctx.receiptItems(id,it) }.orEmpty()
                                ctx.db.withTransaction {
                                    if (prompt != null && ctx.db.inbox().finish(prompt,"SAVED") != 1)
                                        throw AlreadyHandled()
                                    if (!income) {
                                        val match = dao.similarExpense(sum,entry.timestamp-180000,entry.timestamp+180000)
                                        val signature = "$match:$sum:${entry.timestamp}"
                                        if (match != null && confirmedMatch != signature) {
                                            throw SimilarExpense(signature)
                                        }
                                    }
                                    dao.saveTransactionWithReceiptItems(entry,items)
                                    if (raw != null) ctx.claimReceipt(id,raw)
                                }
                            }
                            else ctx.db.withTransaction {
                                val current = requireNotNull(dao.lookup(id))
                                require(current.status != TransactionStatus.DELETE_PENDING)
                                dao.update(current.copy(amount=sum,merchant=entry.merchant,timestamp=entry.timestamp,
                                    category=entry.category,status=TransactionStatus.EDIT_PENDING))
                            }
                            ctx.refreshBudget()
                            close()
                        } catch (_: AlreadyHandled) {
                            android.widget.Toast.makeText(ctx,"Событие уже обработано",android.widget.Toast.LENGTH_SHORT).show()
                            close()
                        } catch (e: SimilarExpense) {
                            confirmedMatch=e.signature
                            error="Похожий расход уже есть за эти 3 минуты. Если это другая покупка, нажмите «Сохранить» ещё раз."
                            saving=false
                        } catch (_: DuplicateReceipt) {
                            error="Этот чек уже прикреплён к покупке"
                            saving=false
                        } catch (e: ReceiptFailure) {
                            error=e.reason + if (posted != null) ". Уберите чек и укажите, что купили. Сумма сохранится в форме." else ". Можно убрать чек и сохранить только операцию."
                            saving=false
                        } catch (_: Exception) {
                            error=if (qr!=null) "Чек недоступен. Повторите или уберите чек для сохранения без товаров" else "Не удалось сохранить операцию"
                            saving=false
                        }
                    }
                }
            }) { Text(if (saving) "Подождите…" else "Сохранить") }
        },
        dismissButton={ TextButton(enabled=!saving,onClick=close) { Text("Отмена") } }
    )
}
