package com.example.smartbudget.domain.parser

import com.example.smartbudget.domain.model.NotificationSource
import com.example.smartbudget.domain.model.ParsedNotificationEvent

class SberbankNotificationParser : NotificationParser {
    override val supportedPackages: Set<String> = setOf(PACKAGE_NAME)

    override fun parse(
        packageName: String,
        title: String?,
        text: String?,
        postTime: Long
    ): ParsedNotificationEvent? {
        if (packageName !in supportedPackages || title == null ||
            title.startsWith(TRANSFER_PREFIX, ignoreCase = true)
        ) {
            return null
        }

        val merchant = extractMerchant(title) ?: return null
        val message = text ?: return null
        val amount = AMOUNT_REGEX.find(message)?.groupValues?.getOrNull(1)?.toNotificationAmount()
            ?: return null
        val cardLast4 = CARD_REGEX.find(message)?.groupValues?.getOrNull(1)

        return ParsedNotificationEvent(
            source = NotificationSource.BANK_APP,
            packageName = packageName,
            amount = amount,
            timestamp = postTime,
            merchant = merchant,
            bankName = BANK_NAME,
            cardLast4 = cardLast4
        )
    }

    private fun extractMerchant(title: String): String? {
        val merchant = when {
            title.startsWith(SBP_PURCHASE_PREFIX) ->
                title.removePrefix(SBP_PURCHASE_PREFIX)
            title.startsWith(PURCHASE_PREFIX) ->
                title.removePrefix(PURCHASE_PREFIX)
            else -> return null
        }.trim()
        return merchant.takeIf(String::isNotEmpty)
    }

    private companion object {
        const val PACKAGE_NAME = "ru.sberbankmobile"
        const val BANK_NAME = "СберБанк"
        const val TRANSFER_PREFIX = "Перевод"
        const val SBP_PURCHASE_PREFIX = "Покупка по СБП "
        const val PURCHASE_PREFIX = "Покупка "
        val AMOUNT_REGEX = Regex(
            """^\s*([0-9][0-9\s\u00A0\u202F]*(?:[,.][0-9]+)?)\s*₽"""
        )
        val CARD_REGEX = Regex(
            """карты\s+(?:МИР|Visa|MC)[\s\u00A0\u202F•·.*]+([0-9]{4})(?![0-9])""",
            RegexOption.IGNORE_CASE
        )
    }
}
