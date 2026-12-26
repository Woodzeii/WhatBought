package com.example.smartbudget.domain.parser

import com.example.smartbudget.domain.model.ParsedNotificationEvent

interface NotificationParser {
    val supportedPackages: Set<String>

    fun parse(
        packageName: String,
        title: String?,
        text: String?,
        postTime: Long
    ): ParsedNotificationEvent?
}
