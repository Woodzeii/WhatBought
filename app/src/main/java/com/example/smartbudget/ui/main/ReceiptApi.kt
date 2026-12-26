package com.example.smartbudget.ui.main

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.smartbudget.service.settings
import java.net.URL
import java.net.URLEncoder
import java.security.KeyStore
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject

private const val ALIAS = "WhatBought.Receipts"
private fun secret(): SecretKey {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    return store.getKey(ALIAS,null) as? SecretKey ?: KeyGenerator.getInstance("AES","AndroidKeyStore").run {
        init(KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        generateKey()
    }
}

fun Context.saveToken(value: String) {
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE,secret())
    val encrypted = cipher.doFinal(value.toByteArray())
    check(settings.edit().putString("receiptToken",Base64.encodeToString(encrypted,Base64.NO_WRAP))
        .putString("receiptIv",Base64.encodeToString(cipher.iv,Base64.NO_WRAP)).commit())
}

fun Context.readToken(): String? {
    val text = settings.getString("receiptToken",null) ?: return null
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    val iv = Base64.decode(settings.getString("receiptIv",null)!!,Base64.NO_WRAP)
    cipher.init(Cipher.DECRYPT_MODE,secret(),GCMParameterSpec(128,iv))
    return String(cipher.doFinal(Base64.decode(text,Base64.NO_WRAP)),Charsets.UTF_8)
}

class ReceiptFailure(val reason: String) : Exception()
fun parseCheck(response: JSONObject): JSONObject {
    if (response.optInt("code") != 1) throw ReceiptFailure("Сервис не выдал чек. Проверьте ключ и лимит или повторите позже")
    return response.getJSONObject("data").getJSONObject("json")
}

fun loadCheck(token: String, raw: String): JSONObject {
    val conn = URL("https://proverkacheka.com/api/v1/check/get").openConnection() as HttpsURLConnection
    try {
        conn.instanceFollowRedirects = false
        conn.connectTimeout = 15000
        conn.readTimeout = 45000
        conn.doOutput = true
        conn.setRequestProperty("Content-Type","application/x-www-form-urlencoded; charset=UTF-8")
        val params = "token=" + URLEncoder.encode(token,"UTF-8") + "&qrraw=" + URLEncoder.encode(raw,"UTF-8")
        conn.outputStream.use { it.write(params.toByteArray()) }
        when (conn.responseCode) {
            401,403 -> throw ReceiptFailure("Сервис отклонил API-ключ")
            429 -> throw ReceiptFailure("Лимит запросов исчерпан")
            !in 200..299 -> throw ReceiptFailure("Сервис чеков недоступен. Повторите позже")
        }
        return parseCheck(JSONObject(conn.inputStream.bufferedReader().use { it.readText() }))
    } finally { conn.disconnect() }
}
