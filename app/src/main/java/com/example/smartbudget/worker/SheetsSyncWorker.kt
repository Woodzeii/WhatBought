package com.example.smartbudget.worker

import android.content.Context
import android.net.Uri
import androidx.work.*
import com.example.smartbudget.service.*
import com.google.android.gms.auth.api.identity.*
import com.google.android.gms.common.api.Scope
import java.net.*
import java.io.IOException
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.tasks.await
import org.json.*

fun schedule(context: Context, periodic: Boolean = false) {
    val wm = WorkManager.getInstance(context)
    val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    if (periodic) {
        wm.enqueueUniquePeriodicWork("daily", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SheetsSyncWorker>(30, TimeUnit.MINUTES).setConstraints(net).build())
    } else if (context.settings.contains("sheet")) {
        wm.enqueueUniqueWork("send", ExistingWorkPolicy.APPEND_OR_REPLACE,
            OneTimeWorkRequestBuilder<SheetsSyncWorker>().setConstraints(net).build())
    }
}

fun googleRequest(created: Boolean) = AuthorizationRequest.builder()
    .setRequestedScopes(listOf(Scope(if (created) "https://www.googleapis.com/auth/drive.file" else "https://www.googleapis.com/auth/spreadsheets"))).build()

fun request(url: String, token: String, body: JSONObject? = null): JSONObject {
    val conn = URL(url).openConnection() as javax.net.ssl.HttpsURLConnection
    try {
        conn.instanceFollowRedirects = false
        conn.connectTimeout = 15000
        conn.readTimeout = 30000
        conn.setRequestProperty("Authorization", "Bearer $token")
        if (body != null) {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
        }
        if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode}")
        return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
    } finally { conn.disconnect() }
}

class Sheets(val id: String, val token: String) {
    val base = "https://sheets.googleapis.com/v4/spreadsheets/$id/values/"
    fun read(range: String): List<JSONArray> {
        val rows = request(base + Uri.encode(range), token).optJSONArray("values") ?: return emptyList()
        return List(rows.length()) { rows.getJSONArray(it) }
    }
    private val sheetIds by lazy {
        val tabs = request("https://sheets.googleapis.com/v4/spreadsheets/$id?fields=sheets.properties",token)
            .getJSONArray("sheets")
        List(tabs.length()) { tabs.getJSONObject(it).getJSONObject("properties") }
            .associate { it.getString("title") to it.getInt("sheetId") }
    }
    fun hasRegistry() = sheetIds.containsKey("Категории") && read("'Категории'!A1").firstOrNull()?.optString(0) == "Название расхода"
    fun append(tab: String, rows: List<JSONArray>) {
        val data = JSONArray()
        for (row in rows) {
            val cells = JSONArray()
            if (tab == "Транзакции") cells.put(JSONObject())
            for (i in 0 until row.length()) {
                val cell = JSONObject()
                if (!row.isNull(i)) {
                    val value = row.get(i)
                    val key = if (value is Number) "numberValue" else "stringValue"
                    cell.put("userEnteredValue",JSONObject().put(key,value))
                }
                cells.put(cell)
            }
            data.put(JSONObject().put("values",cells))
        }
        val append = JSONObject().put("sheetId",sheetIds.getValue(tab))
            .put("rows",data).put("fields","userEnteredValue")
        val requests = JSONArray().put(JSONObject().put("appendCells",append))
        request("https://sheets.googleapis.com/v4/spreadsheets/$id:batchUpdate",token,
            JSONObject().put("requests",requests))
    }
    fun pick(row: Int, name: String, income: Boolean) {
        val col = if (income) "J" else "E"
        val data = JSONObject().put("range", "'Транзакции'!$col$row").put("values", JSONArray().put(JSONArray().put(name)))
        request(base + ":batchUpdate", token, JSONObject().put("valueInputOption","RAW").put("data", JSONArray().put(data)))
    }
}

internal val syncLock = kotlinx.coroutines.sync.Mutex()
class SheetsSyncWorker(val ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        syncLock.lock()
        try {
            val dao = ctx.db.transactionDao()
            dao.expire(midnight())
            val prefs = ctx.settings
            val id = prefs.getString("sheet", null) ?: return@withContext Result.success()
            val auth = Identity.getAuthorizationClient(ctx).authorize(googleRequest(prefs.getBoolean("created",false))).await()
            val sheets = Sheets(id, auth.accessToken ?: error("OAuth"))
            val slots = sheets.read("'Сводка'!" + prefs.getString("range","B28:B44"))
                .map { it.optString(0).trim() }
            val names = slots.filter { it.isNotEmpty() }.distinct()
            val gains = sheets.read("'Сводка'!H28:H34").map { it.optString(0).trim() }
            val (aliases,incomeAliases) = if (prefs.getBoolean("registry",false)) sheets.rememberLabels(slots,gains)
                else emptyMap<String,String>() to emptyMap<String,String>()
            if (prefs.getString("sheet", null) != id) return@withContext Result.success()
            prefs.edit().putString("incomeNames",gains.joinToString("\n")).apply()
            require(names.isNotEmpty())
            if (prefs.getString("sheet", null) != id) return@withContext Result.success()
            if (names != ctx.categories()) {
                prefs.edit().putString("categories", names.joinToString("\n")).apply()
                ctx.refreshBudget(enqueue = false)
            }
            val pending = dao.getPendingSyncTransactions()
            val rows = if (pending.isEmpty()) emptyList() else sheets.read("'Транзакции'!B:O")
            val knownItems by lazy { sheets.read("'Позиции'!A:A").map { it.optString(0) }.toSet() }
            var invalid = 0
            for (tx in pending) {
                if (prefs.getString("sheet", null) != id) break
                val income = tx.sources == com.example.smartbudget.ui.main.MANUAL_INCOME
                val label = tx.category?.let { (if (income) incomeAliases else aliases)[it.lowercase()] ?: it }
                if (label != null && label !in (if (income) gains else names)) {
                    dao.updateStatus(tx.uuid, com.example.smartbudget.domain.model.TransactionStatus.SYNC_ERROR)
                    invalid++
                    continue
                }
                val index = rows.indexOfFirst { it.optString(13) == tx.uuid }
                if (index < 0) {
                    val date = Instant.ofEpochMilli(tx.timestamp).atZone(ZoneId.systemDefault())
                        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
                    val row = syncRow(income,date,tx.amount,tx.merchant.orEmpty(),label.orEmpty(),tx.uuid)
                    sheets.append("Транзакции", listOf(row))
                } else if (label != null && rows[index].optString(if (income) 8 else 3).isBlank()) {
                    sheets.pick(index + 1, label,income)
                }
                if (prefs.getString("sheet", null) != id) break
                val items = ctx.db.receiptItemDao().getForTransaction(tx.uuid)
                if (items.isNotEmpty() && tx.uuid !in knownItems) {
                    sheets.append("Позиции", items.map {
                        JSONArray().put(tx.uuid).put(it.name).put(it.quantity).put(it.price).put(it.totalSum)
                    })
                }
                dao.confirm(tx.uuid, tx.category, items.size)
            }
            prefs.edit().putString("state", if (invalid > 0) "Проверьте категории: $invalid" else "Синхронизировано · " + LocalTime.now().withNano(0)).apply()
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val reason = if (e is IllegalArgumentException && e.message?.startsWith("Название") == true) e.message else if (e is IOException && e.message?.startsWith("HTTP ") == true) e.message else "проверьте сеть, доступ и диапазон"
            ctx.settings.edit().putString("state", "Ошибка Sheets · $reason").apply()
            if (e is IOException && runAttemptCount < 4) Result.retry() else Result.success()
        } finally { syncLock.unlock() }
    }
}
fun syncRow(income: Boolean, date: String, amount: Double, description: String, category: String, id: String): JSONArray {
    // Relative to B:O. Each manual income owns its own row and UUID.
    val row = JSONArray().put(if (income) 5 else 0,date)
    row.put(amount).put(description).put(category)
    return row.put(13,id)
}
