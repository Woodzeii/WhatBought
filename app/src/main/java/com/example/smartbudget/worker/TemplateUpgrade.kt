package com.example.smartbudget.worker

import android.content.Context
import com.example.smartbudget.service.settings
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

fun additions(names: List<String>, previous: Map<String, Int>): Map<String, Int> {
    val result = mutableMapOf<String, Int>()
    val used = mutableSetOf<String>()
    names.forEachIndexed { index, name ->
        if (name.isBlank()) return@forEachIndexed
        val label = name.trim().lowercase()
        val old = previous[label]
        require(used.add(label) && (old == null || old == index + 1)) {
            "Название уже принадлежит другой строке. Проверьте лист Категории"
        }
        if (old == null) result[name] = index + 1
    }
    return result
}

fun Sheets.rememberLabels(expenses: List<String>, income: List<String>): Pair<Map<String,String>,Map<String,String>> {
    val history = read("'Категории'!A2:E501")

    fun codes(col: Int) = history.filter { it.optString(col).isNotBlank() }
        .associate { it.getString(col).trim().lowercase() to it.getInt(col+1) }
    val previous = codes(0)
    val costs = additions(expenses,previous).entries.toList()
    val gains = additions(income,codes(3)).entries.toList()
    val size = maxOf(costs.size,gains.size)
    require(history.size + size <= 500) { "Заполнен справочник категорий" }
    if (size > 0) append("Категории",List(size) { i ->
        val row = JSONArray()
        costs.getOrNull(i)?.let { row.put(it.key).put(it.value) }
        gains.getOrNull(i)?.let { row.put(3,it.key).put(4,it.value) }
        row
    })
    return previous.mapValues { expenses.getOrNull(it.value-1).orEmpty() } to
        codes(3).mapValues { income.getOrNull(it.value-1).orEmpty() }
}

private fun Sheets.raw(range: String) = request(base + "/" + android.net.Uri.encode(range) +
    "?valueRenderOption=UNFORMATTED_VALUE&dateTimeRenderOption=SERIAL_NUMBER",token)
    .optJSONArray("values") ?: JSONArray()

private fun Sheets.writeRows(range: String, rows: JSONArray) {
    if (rows.length() == 0) return
    val data = JSONObject().put("range",range).put("values",rows)
    request(base + ":batchUpdate",token,JSONObject().put("valueInputOption","RAW")
        .put("data",JSONArray().put(data)))
}

// A copy keeps the original spreadsheet intact even if the transfer fails.
suspend fun Context.upgradeTemplate(token: String) = syncLock.withLock {
    val old = settings.getString("sheet",null) ?: error("Disconnected")
    require(settings.getBoolean("created",false))
    val source = Sheets(old,token)
    val blocks = source.hasRegistry()
    require(!source.hasStarts()) { "Шаблон уже обновлён" }
    val costs = source.raw("'Сводка'!B28:B44")
    val gains = source.raw("'Сводка'!H28:H34")
    val transactions = source.raw("'Транзакции'!A5:O")
    val items = source.raw("'Позиции'!A2:E")
    require(transactions.length() <= 3000 && items.length() <= 5000) { "Превышен размер шаблона" }
    val id = uploadTemplate(token)
    val target = Sheets(id,token)
    target.ensureGrid()
    for (range in listOf("'Сводка'!J3:J4","'Планирование'!C2"))
        target.writeRows(range,source.raw(range))
    if (blocks) {
        val history = source.raw("'Категории'!A2:E501")
        target.writeRows("'Категории'!A2",history)
        val amounts = source.raw("'Планирование'!C6:F6869")
        val flat = JSONArray()
        for (month in 0..311) {
            val record = JSONArray()
            for (index in 0..23) {
                val line = planRow(month) - 6 + 2 + (index % 17)
                val col = if (index < 17) 0 else 3
                record.put(amounts.optJSONArray(line)?.opt(col) ?: JSONObject.NULL)
            }
            flat.put(record)
        }
        target.importPlans(flat)
    } else target.importPlans(source.raw("'Планирование'!B6:Y317"))
    fun labels(rows: JSONArray, count: Int) = List(count) { rows.optJSONArray(it)?.optString(0).orEmpty() }
    val expenseNames = labels(costs,17)
    val incomeNames = labels(gains,7)
    target.writeRows("'Сводка'!B28",JSONArray(expenseNames.map { listOf(it) }))
    target.writeRows("'Сводка'!H28",JSONArray(incomeNames.map { listOf(it) }))
    target.rememberLabels(expenseNames,incomeNames)
    suspend fun transfer(tab: String, start: Int, end: String, rows: JSONArray) {
        for (i in 0 until rows.length() step 250) {
            val chunk = JSONArray()
            for (j in i until minOf(i+250,rows.length())) chunk.put(rows.getJSONArray(j))
            target.writeRows("'$tab'!A${i+start}",chunk)
        }
        check(target.raw("'$tab'!A$start:$end").length() == rows.length())
    }
    transfer("Транзакции",5,"O",transactions)
    transfer("Позиции",2,"E",items)
    check(settings.getString("sheet",null)==old)
    val total = target.raw("'Сводка'!E26").optJSONArray(0)?.opt(0)
    require(total is Number) { "Проверьте даты и суммы. Исходная таблица сохранена" }
    settings.edit().putString("sheet",id).putBoolean("registry",true).putBoolean("monthlyStarts",true).putString("range","B28:B44")
        .putString("state","Шаблон обновлён · исходная таблица сохранена").commit()
    schedule(this)
}

fun planRow(monthIndex: Int): Int {
    require(monthIndex in 0..311)
    return 6 + Math.floorMod(monthIndex - 83, 312) * 22
}

private fun Sheets.importPlans(old: JSONArray) {
    val updates = mutableListOf<JSONObject>()
    for (month in 0 until old.length()) {
        val fields = old.getJSONArray(month)
        for ((column,start,count) in listOf(Triple("C",0,17),Triple("F",17,7))) {
            val sums = JSONArray()
            var hasValue = false
            for (j in start until start+count) {
                val value = fields.opt(j)
                if (value != null && value != JSONObject.NULL && value != "") hasValue = true
                sums.put(JSONArray().put(value ?: JSONObject.NULL))
            }
            if (hasValue) updates.add(JSONObject().put("range","'Планирование'!$column${planRow(month)+2}")
                .put("values",sums))
        }
    }
    for (chunk in updates.chunked(80)) {
        request(base + ":batchUpdate",token,JSONObject().put("valueInputOption","RAW")
            .put("data",JSONArray(chunk)))
    }
}

fun Sheets.ensureGrid() {
    val metadata = request("https://sheets.googleapis.com/v4/spreadsheets/$id?fields=properties.locale,sheets.properties",token)
    val list = metadata.getJSONArray("sheets")
    val tabs = List(list.length()) { list.getJSONObject(it).getJSONObject("properties") }
        .associateBy { it.getString("title") }
    val changes = JSONArray()
    for ((title,min) in mapOf("Транзакции" to 3004, "Позиции" to 5001, "Категории" to 501,
        "Планирование" to 6869, "Даты" to 3004)) {
        val props = tabs.getValue(title)
        val count = props.getJSONObject("gridProperties").getInt("rowCount")
        if (count < min) changes.put(JSONObject().put("appendDimension",JSONObject()
            .put("sheetId",props.getInt("sheetId")).put("dimension","ROWS").put("length",min-count)))
    }
    val txId = tabs.getValue("Транзакции").getInt("sheetId")
    for ((col,ref) in mapOf(4 to "\$B\$28:\$B\$44",9 to "\$H\$28:\$H\$34")) {
        val range = JSONObject().put("sheetId",txId).put("startRowIndex",4)
            .put("startColumnIndex",col).put("endColumnIndex",col+1)
        val condition = JSONObject().put("type","ONE_OF_RANGE")
            .put("values",JSONArray().put(JSONObject().put("userEnteredValue","='Сводка'!$ref")))
        val rule = JSONObject().put("condition",condition).put("showCustomUi",true).put("strict",false)
        changes.put(JSONObject().put("setDataValidation",JSONObject().put("range",range).put("rule",rule)))
    }
    changes.put(JSONObject().put("updateDimensionProperties",JSONObject()
        .put("range",JSONObject().put("sheetId",txId).put("dimension","COLUMNS")
            .put("startIndex",10).put("endIndex",15))
        .put("properties",JSONObject().put("hiddenByUser",true)).put("fields","hiddenByUser")))
    val locale = java.util.Locale.forLanguageTag(metadata.getJSONObject("properties").getString("locale").replace('_','-'))
    val sep = if (java.text.DecimalFormatSymbols.getInstance(locale).decimalSeparator == ',') ";" else ","
    val gid = tabs.getValue("Планирование").getInt("sheetId")
    val row = "(6+MOD((J4-2020)*12+MONTH(J5)-84${sep}312)*22)"
    val link = "=HYPERLINK(\"https://docs.google.com/spreadsheets/d/$id/edit#gid=$gid&range=B\"&$row$sep\"Открыть план • \"&J3&\" \"&J4)"
    val cell = JSONObject().put("userEnteredValue",JSONObject().put("formulaValue",link))
    val pos = JSONObject().put("sheetId",tabs.getValue("Сводка").getInt("sheetId"))
        .put("rowIndex",5).put("columnIndex",1)
    changes.put(JSONObject().put("updateCells",JSONObject().put("start",pos)
        .put("rows",JSONArray().put(JSONObject().put("values",JSONArray().put(cell))))
        .put("fields","userEnteredValue")))
    request("https://sheets.googleapis.com/v4/spreadsheets/$id:batchUpdate",token,
        JSONObject().put("requests",changes))
}
fun Sheets.hasStarts() = read("'Планирование'!E23").firstOrNull()?.optString(0) == "Задать старт"
