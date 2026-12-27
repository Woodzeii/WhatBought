package com.example.smartbudget.ui.main

import android.os.Bundle
import com.example.smartbudget.service.dismissReminder
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.example.smartbudget.ui.theme.SmartBudgetTheme

class QuickEntryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mode = intent.action
        intent.getStringExtra("prompt")?.let { dismissReminder(it) }
        val posted = intent.getLongExtra("posted",0L).takeIf { it > 0 }
        val provider = intent.getStringExtra("provider")
        setContent {
            SmartBudgetTheme {
                ManualEntry(initialMode = mode, posted = posted, provider = provider, prompt = intent.getStringExtra("prompt")) { finish() }
            }
        }
    }
}
