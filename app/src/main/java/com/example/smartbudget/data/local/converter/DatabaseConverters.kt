package com.example.smartbudget.data.local.converter

import androidx.room.TypeConverter
import com.example.smartbudget.domain.model.TransactionStatus
import java.math.BigDecimal
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class DatabaseConverters {
    @TypeConverter
    fun transactionStatusToString(value: TransactionStatus): String = value.name

    @TypeConverter
    fun stringToTransactionStatus(value: String): TransactionStatus =
        TransactionStatus.valueOf(value)

    @TypeConverter
    fun bigDecimalToString(value: BigDecimal?): String? = value?.toPlainString()

    @TypeConverter
    fun stringToBigDecimal(value: String?): BigDecimal? = value?.let(::BigDecimal)

    @TypeConverter
    fun stringListToString(value: List<String>?): String? =
        value?.let { Json.encodeToString(it) }

    @TypeConverter
    fun stringToStringList(value: String?): List<String>? =
        value?.let { Json.decodeFromString<List<String>>(it) }
}
