package com.example.smartbudget.ui.main

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import com.example.smartbudget.worker.schedule
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.launch

const val MANUAL_INCOME = "MANUAL_INCOME"
fun manualAmount(value: String): Double? {
    val normalized = value.trim().replace(" ","").replace("\u00a0","").replace(',','.')
    if (!normalized.matches(Regex("[0-9]{1,10}([.][0-9]{1,2})?"))) return null
    return normalized.toDoubleOrNull()?.takeIf { it > 0 }
}

fun Context.incomes() = settings.getString("incomeNames",null)?.lines()?.filter { it.isNotBlank() }
    ?.takeIf { it.isNotEmpty() } ?: listOf("Зарплата","Стипендия","Подработка","Кешбэк","Подарки","Проценты","Прочие доходы")

@Composable
fun ManualEntry(close: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var income by rememberSaveable { mutableStateOf(false) }
    var amount by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var timestamp by rememberSaveable { mutableLongStateOf(System.currentTimeMillis()) }
    val time = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault())
    val id = rememberSaveable { UUID.randomUUID().toString() }
    val names = if (income) ctx.incomes() else ctx.categories()
    AlertDialog(
        onDismissRequest = { if (!saving) close() },
        title = { Text("Новая операция") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    listOf(false,true).forEach { kind ->
                        FilterChip(selected = income == kind,onClick = {
                            if (kind != income) { income = kind; category = null }
                        },label = { Text(if (kind) "Доход" else "Расход") })
                    }
                }
                OutlinedTextField(amount,{ amount = it; error = "" },singleLine=true,
                    label={ Text("Сумма, ₽") },keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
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
                Box {
                    OutlinedButton(onClick={ menu=true },modifier=Modifier.fillMaxWidth()) {
                        Text(category ?: "Выбрать категорию ▾")
                    }
                    DropdownMenu(expanded=menu,onDismissRequest={ menu=false }) {
                        DropdownMenuItem(text={ Text("Без категории") },onClick={ category=null; menu=false })
                        names.forEach { name ->
                            DropdownMenuItem(text={ Text(name) },onClick={ category=name; menu=false })
                        }
                    }
                }
                OutlinedTextField(description,{ description=it.take(250) },singleLine=true,
                    label={ Text("Описание") },placeholder={ Text("Необязательно") })
                if (error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(enabled=!saving,onClick={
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
                            ctx.db.transactionDao().insert(entry)
                            schedule(ctx)
                            close()
                        } catch (_: Exception) {
                            error="Проверьте список операций и повторите попытку"
                            saving=false
                        }
                    }
                }
            }) { Text("Сохранить") }
        },
        dismissButton={ TextButton(enabled=!saving,onClick=close) { Text("Отмена") } }
    )
}
