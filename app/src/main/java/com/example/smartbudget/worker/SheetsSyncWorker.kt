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

fun googleRequest() = AuthorizationRequest.builder()
    .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/spreadsheets"))).build()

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

private class Sheets(val id: String, val token: String) {
    val base = "https://sheets.googleapis.com/v4/spreadsheets/$id/values/"
    fun read(range: String): List<JSONArray> {
        val rows = request(base + Uri.encode(range), token).optJSONArray("values") ?: return emptyList()
        return List(rows.length()) { rows.getJSONArray(it) }
    }
    fun append(range: String, rows: List<JSONArray>) {
        request(base + Uri.encode(range) + ":append?valueInputOption=RAW&insertDataOption=INSERT_ROWS",
            token, JSONObject().put("values", JSONArray(rows)))
    }
    fun pick(row: Int, name: String) {
        val data = JSONObject().put("range", "'Транзакции'!E$row").put("values", JSONArray().put(JSONArray().put(name)))
        request(base + ":batchUpdate", token, JSONObject().put("valueInputOption","RAW").put("data", JSONArray().put(data)))
    }
}

private val syncLock = kotlinx.coroutines.sync.Mutex()
class SheetsSyncWorker(val ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        syncLock.lock()
        try {
            val dao = ctx.db.transactionDao()
            dao.expire(midnight())
            val prefs = ctx.settings
            val id = prefs.getString("sheet", null) ?: return@withContext Result.success()
            val auth = Identity.getAuthorizationClient(ctx).authorize(googleRequest()).await()
            val sheets = Sheets(id, auth.accessToken ?: error("OAuth"))
            val names = sheets.read("'Сводка'!" + prefs.getString("range","A2:A"))
                .map { it.optString(0).trim() }.filter { it.isNotEmpty() }.distinct()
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
                if (tx.category != null && tx.category !in names) {
                    dao.updateStatus(tx.uuid, com.example.smartbudget.domain.model.TransactionStatus.SYNC_ERROR)
                    invalid++
                    continue
                }
                val index = rows.indexOfFirst { it.optString(13) == tx.uuid }
                if (index < 0) {
                    val date = Instant.ofEpochMilli(tx.timestamp).atZone(ZoneId.systemDefault())
                        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
                    val row = JSONArray().put(date).put(tx.amount).put(tx.merchant.orEmpty()).put(tx.category.orEmpty())
                    row.put(13, tx.uuid)
                    sheets.append("'Транзакции'!B:O", listOf(row))
                } else if (tx.category != null && rows[index].optString(3).isBlank()) {
                    sheets.pick(index + 1, tx.category)
                }
                if (prefs.getString("sheet", null) != id) break
                val items = ctx.db.receiptItemDao().getForTransaction(tx.uuid)
                if (items.isNotEmpty() && tx.uuid !in knownItems) {
                    sheets.append("'Позиции'!A:E", items.map {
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
            val reason = if (e is IOException && e.message?.startsWith("HTTP ") == true) e.message else "проверьте сеть, доступ и диапазон"
            ctx.settings.edit().putString("state", "Ошибка Sheets · $reason").apply()
            if (e is IOException && runAttemptCount < 4) Result.retry() else Result.success()
        } finally { syncLock.unlock() }
    }
}

