package com.example.smartbudget.ui.main

import android.os.Bundle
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
    return fields.getValue("s").toBigDecimal().movePointRight(2).longValueExact()
}

class ScanActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra("id") ?: return finish()
        lifecycleScope.launch {
            val url = settings.getString("proxy","").orEmpty()
            val key = settings.getString("key","").orEmpty()
            var message = "Введите API-ключ proverkacheka.com в настройках"
            try {
                val token = withContext(Dispatchers.IO) { readToken() }
                require(token != null || (url.startsWith("https://") && key.isNotBlank()))
                message = "QR не прочитан. Выберите категорию вручную"
                val raw = GmsBarcodeScanning.getClient(this@ScanActivity).startScan().await().rawValue!!
                val cents = fiscalAmount(raw)
                val tx = db.transactionDao().lookup(id)!!
                message = "Сумма чека не совпадает с покупкой"
                require(cents == (tx.amount * 100).roundToLong())
                message = "Чек недоступен. Выберите категорию вручную"
                val result = withContext(Dispatchers.IO) {
                    if (token != null) loadCheck(token,raw)
                    else request(url, key, JSONObject().put("qr", raw))
                }
                require(result.getLong("totalSum") == cents)
                val lines = result.getJSONArray("items")
                require(lines.length() in 1..1000)
                val items = List(lines.length()) {
                    val line = lines.getJSONObject(it)
                    ReceiptItemEntity(transactionUuid = id, name = line.getString("name"),
                        quantity = line.getDouble("quantity"), price = line.getLong("price") / 100.0,
                        totalSum = line.getLong("sum") / 100.0)
                }
                message = "Чек уже сохранён"
                db.withTransaction {
                    require(db.receiptItemDao().getForTransaction(id).isEmpty())
                    db.receiptItemDao().insertAll(items)
                    db.transactionDao().updateStatus(id, TransactionStatus.CATEGORIZED_READY_TO_SYNC)
                }
                refreshBudget()
                message = "Сохранено позиций: ${items.size}"
            } catch (e: Exception) {
                if (e is ReceiptFailure) message = e.reason
                if (!isActive) return@launch
                startActivity(Intent(this@ScanActivity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
            }
            Toast.makeText(this@ScanActivity, message, Toast.LENGTH_LONG).show()
            finish()
        }
    }
}

