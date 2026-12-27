package com.example.smartbudget.ui.main

import android.os.Bundle
import android.content.Context
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.coroutines.resume
import android.content.Intent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import androidx.room.withTransaction
import com.example.smartbudget.data.local.entity.ReceiptItemEntity
import com.example.smartbudget.domain.model.TransactionStatus
import com.example.smartbudget.service.*
import com.example.smartbudget.worker.request
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.*
import kotlinx.coroutines.tasks.await
import org.json.JSONObject
import kotlin.math.roundToLong

fun fiscalAmount(raw: String): Long {
    require(raw.length <= 256 && raw.matches(Regex("[a-z0-9T=&.]+")))
    val fields = raw.split("&").associate { it.substringBefore("=") to it.substringAfter("=") }
    require(fields["n"] == "1" && listOf("fn","i","fp").all { fields[it]?.matches(Regex("[0-9]+")) == true })
    require(fields["t"]?.matches(Regex("[0-9]{8}T[0-9]{4,6}")) == true)
    require(fields.getValue("s").matches(Regex("[0-9]{1,10}([.][0-9]{1,2})?")))
    return fields.getValue("s").toBigDecimal().movePointRight(2).longValueExact().also { require(it > 0) }
}

internal fun receiptKey(raw: String): String {
    fiscalAmount(raw)
    val fields = raw.split("&").associate { it.substringBefore("=") to it.substringAfter("=") }
    val identity = listOf("fn","i","fp").joinToString(":") {
        fields.getValue(it).trimStart('0').ifEmpty { "0" }
    }
    return java.util.UUID.nameUUIDFromBytes(identity.toByteArray()).toString()
}

internal class DuplicateReceipt : Exception()

internal suspend fun Context.claimReceipt(id: String, raw: String) {
    val link = com.example.smartbudget.data.local.ReceiptLink(id,receiptKey(raw))
    if (db.receiptLinks().claim(link) == -1L) throw DuplicateReceipt()
}

fun fiscalTime(raw: String): Long {
    val value = raw.split("&").first { it.startsWith("t=") }.drop(2)
    val parser = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmm[ss]").withResolverStyle(java.time.format.ResolverStyle.STRICT)
    return LocalDateTime.parse(value,parser).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}

suspend fun Context.receiptItems(id: String, raw: String): List<ReceiptItemEntity> = withContext(Dispatchers.IO) {
    val cents = fiscalAmount(raw)
    if (db.receiptLinks().exists(receiptKey(raw))) throw DuplicateReceipt()
    val token = readToken()
    val url = settings.getString("proxy","").orEmpty()
    val key = settings.getString("key","").orEmpty()
    val result = when {
        token != null -> loadCheck(token,raw)
        url.startsWith("https://") && key.isNotBlank() -> request(url,key,JSONObject().put("qr",raw))
        else -> throw ReceiptFailure("Для загрузки товаров укажите API-ключ в настройках")
    }
    if (result.getLong("totalSum") != cents) throw ReceiptFailure("Сумма от сервиса не совпадает с QR. Чек не прикреплён")
    val lines = result.getJSONArray("items")
    require(lines.length() in 1..1000)
    List(lines.length()) {
        val line = lines.getJSONObject(it)
        ReceiptItemEntity(transactionUuid=id,name=line.getString("name"),
            quantity=line.getDouble("quantity"),price=line.getLong("price") / 100.0,
            totalSum=line.getLong("sum") / 100.0)
    }
}

class ScanActivity : ComponentActivity() {
    private suspend fun confirmPrice(old: Double, amount: Double) = suspendCancellableCoroutine<Boolean> { result ->
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Заменить сумму покупки?")
            .setMessage("В операции %.2f ₽, в чеке %.2f ₽. Проверьте, что это та же покупка.".format(old,amount))
            .setPositiveButton("Взять сумму чека") { _,_ -> result.resume(true) }
            .setNegativeButton("Отмена") { _,_ -> result.resume(false) }
            .setOnCancelListener { result.resume(false) }.show()
        result.invokeOnCancellation { dialog.dismiss() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra("id") ?: return finish()
        lifecycleScope.launch {
            var message = "QR не прочитан. Выберите категорию вручную"
            try {
                val raw = GmsBarcodeScanning.getClient(this@ScanActivity).startScan().await().rawValue!!
                val cents = fiscalAmount(raw)
                val tx = db.transactionDao().lookup(id)!!
                if (db.receiptLinks().exists(receiptKey(raw))) throw DuplicateReceipt()
                val changed = cents != (tx.amount * 100).roundToLong()
                if (changed && !confirmPrice(tx.amount,cents/100.0)) return@launch finish()
                message = "Чек недоступен. Повторите позже"
                val items = receiptItems(id,raw)
                message = "Покупка изменилась или чек уже сохранён"
                db.withTransaction {
                    val latest = db.transactionDao().lookup(id)!!
                    require(latest.sources != MANUAL_INCOME)
                    require(latest.status != TransactionStatus.DELETE_PENDING && latest.amount == tx.amount)
                    require(db.receiptItemDao().getForTransaction(id).isEmpty())
                    claimReceipt(id,raw)
                    db.receiptItemDao().insertAll(items)
                    db.transactionDao().update(latest.copy(amount=cents/100.0,
                        status=if (changed || latest.status==TransactionStatus.EDIT_PENDING)
                            TransactionStatus.EDIT_PENDING else TransactionStatus.CATEGORIZED_READY_TO_SYNC))
                }
                refreshBudget()
                message = "Сохранено позиций: ${items.size}"
            } catch (e: Exception) {
                if (e is DuplicateReceipt) message = "Этот чек уже прикреплён к покупке"
                if (e is ReceiptFailure) message = e.reason
                if (!isActive) return@launch
                startActivity(Intent(this@ScanActivity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
            }
            Toast.makeText(this@ScanActivity,message,Toast.LENGTH_LONG).show()
            finish()
        }
    }
}
