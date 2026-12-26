package com.example.smartbudget.domain.parser

import com.example.smartbudget.domain.model.ParsedNotificationEvent
import javax.inject.Inject

class NotificationParserManager @Inject constructor() {
    private val parsers: List<NotificationParser> = listOf(
        MirPayNotificationParser(),
        SberbankNotificationParser()
    )

    fun parse(
        packageName: String,
        title: String?,
        text: String?,
        postTime: Long
    ): ParsedNotificationEvent? =
        parsers.firstOrNull { packageName in it.supportedPackages }
            ?.parse(packageName, title, text, postTime)
}
