package com.studybuddy.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.studybuddy.app.StudyBuddyApp
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            StudyBuddyForegroundService.start(context)
            val app = context.applicationContext as? StudyBuddyApp
            app?.appScope?.launch {
                app.studyController.rescheduleDailyAlarms()
            }
        }
    }
}
