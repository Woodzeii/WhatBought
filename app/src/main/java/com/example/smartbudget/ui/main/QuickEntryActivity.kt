package com.example.smartbudget.ui.main

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.example.smartbudget.ui.theme.SmartBudgetTheme

class QuickEntryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mode = intent.action
        setContent {
            SmartBudgetTheme {
                ManualEntry(initialMode = mode) { finish() }
            }
        }
    }
}
