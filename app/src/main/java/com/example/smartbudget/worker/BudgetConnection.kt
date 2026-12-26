package com.example.smartbudget.worker

import android.content.Context
import com.example.smartbudget.service.settings
import java.net.URL
import java.time.LocalDate
import java.util.UUID
import java.io.IOException
import javax.net.ssl.HttpsURLConnection
import org.json.*

fun sheetId(input: String): String {
    val value = input.trim()
    val id = if (value.startsWith("https://docs.google.com/spreadsheets/"))
        value.substringAfter("/d/", "").substringBefore('/').substringBefore('?').substringBefore('#')
    else value
    require(Regex("[A-Za-z0-9_-]{10,}").matches(id)) { "Вставьте ссылку Google Таблиц или ID" }
    return id
}

internal fun Context.uploadTemplate(token: String): String {
    val boundary = UUID.randomUUID().toString()
    val endpoint = "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id"
    val conn = URL(endpoint).openConnection() as HttpsURLConnection
    try {
        conn.instanceFollowRedirects = false
        conn.connectTimeout = 15000
        conn.readTimeout = 90000
        conn.doOutput = true
        conn.setRequestProperty("Authorization","Bearer $token")
        conn.setRequestProperty("Content-Type","multipart/related; boundary=$boundary")
        val metadata = JSONObject().put("name","WhatBought · Мой бюджет")
            .put("mimeType","application/vnd.google-apps.spreadsheet")
        conn.outputStream.use { out ->
            out.write(("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$metadata\r\n" +
                "--$boundary\r\nContent-Type: application/vnd.openxmlformats-officedocument.spreadsheetml.sheet\r\n\r\n").toByteArray())
            assets.open("WhatBought.xlsx").use { it.copyTo(out) }
            out.write("\r\n--$boundary--\r\n".toByteArray())
        }
        if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode}")
        return JSONObject(conn.inputStream.bufferedReader().use { it.readText() }).getString("id")
    } finally { conn.disconnect() }
}

fun Context.connectBudget(token: String, create: Boolean, link: String, range: String) {
    val id = if (create) settings.getString("pendingTemplate",null) ?: uploadTemplate(token).also {
        settings.edit().putString("pendingTemplate",it).commit()
    } else sheetId(link)
    val book = Sheets(id, token)
    val categories = if (create) "B28:B44" else range
    require(Regex("([A-Z]{1,3})[1-9][0-9]*:\\1[0-9]*").matches(categories)) { "Нужен один столбец, например B28:B44" }
    val registry = categories == "B28:B44" && book.hasRegistry()
    if (create && registry) book.ensureGrid()
    val names = book.read("'Сводка'!$categories").map { it.optString(0).trim() }.filter { it.isNotEmpty() }
    require(names.isNotEmpty() && names.distinct().size == names.size) { "Проверьте категории на листе Сводка" }
    val header = book.read("'Транзакции'!B4:O4").firstOrNull()
    require(header != null && header.optString(0).startsWith("Дата",true) &&
        header.optString(1).contains("Сумм",true) && header.optString(3).contains("Категор",true) &&
        header.optString(13).contains("UUID",true)) { "Проверьте заголовки B4, C4, E4 и O4 листа Транзакции" }
    val items = book.read("'Позиции'!A1:E1").firstOrNull()
    require(items != null && items.optString(0).contains("UUID",true) && items.length()==5 &&
        items.optString(2).startsWith("Кол",true) && items.optString(3).startsWith("Цена",true) &&
        items.optString(4).startsWith("Сумм",true)) { "Нужен лист Позиции с заголовками шаблона" }
    if (create) {
        val today = LocalDate.now()
        val months = "Январь Февраль Март Апрель Май Июнь Июль Август Сентябрь Октябрь Ноябрь Декабрь".split(" ")
        val values = JSONArray().put(JSONArray().put(months[today.monthValue-1])).put(JSONArray().put(today.year))
        val data = JSONObject().put("range","'Сводка'!J3:J4").put("values",values)
        request(book.base + ":batchUpdate",token,JSONObject().put("valueInputOption","RAW").put("data",JSONArray().put(data)))
    }
    val monthly = registry && book.hasStarts()
    settings.edit().putBoolean("monthlyStarts",monthly).putBoolean("registry",registry).putString("sheet",id).putBoolean("created",create).putString("range",categories)
        .putString("categories",names.joinToString("\n")).remove("pendingTemplate")
        .putString("state","Таблица подключена · ожидание синхронизации").commit()
    schedule(this)
}
