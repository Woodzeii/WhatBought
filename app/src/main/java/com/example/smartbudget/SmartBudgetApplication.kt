package com.example.smartbudget

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class SmartBudgetApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        com.example.smartbudget.worker.schedule(this, true)
    }
}

