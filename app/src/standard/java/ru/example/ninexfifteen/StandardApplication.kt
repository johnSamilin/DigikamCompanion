package ru.example.ninexfifteen

import android.app.Application
import androidx.work.WorkManager

class StandardApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Both APKs use the same app ID, so WorkManager may still have jobs from the semantic APK.
        WorkManager.getInstance(this).apply {
            cancelUniqueWork(SEMANTIC_SCAN_WORK)
            cancelUniqueWork(SEMANTIC_PERIODIC_WORK)
        }
    }
}
