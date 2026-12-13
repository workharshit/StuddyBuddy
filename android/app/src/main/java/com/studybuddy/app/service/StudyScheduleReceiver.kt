package com.studybuddy.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.studybuddy.app.StudyBuddyApp
import kotlinx.coroutines.launch

class StudyScheduleReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_START_SCHEDULED = "com.studybuddy.app.ACTION_START_SCHEDULED"
        const val ACTION_END_SCHEDULED = "com.studybuddy.app.ACTION_END_SCHEDULED"
        const val EXTRA_PROFILE_ID = "profile_id"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? StudyBuddyApp ?: return
        val pendingResult = goAsync()
        app.appScope.launch {
            try {
                when (intent.action) {
                    ACTION_START_SCHEDULED -> {
                        val snap = app.repository.prefs.getSnapshot()
                        if (snap.schedule.enabled) {
                            val profileId = intent.getStringExtra(EXTRA_PROFILE_ID) ?: snap.schedule.profileId
                            val startMins = snap.schedule.startHour * 60 + snap.schedule.startMinute
                            val endMins = snap.schedule.endHour * 60 + snap.schedule.endMinute
                            val duration = if (endMins > startMins) endMins - startMins else (24 * 60 - startMins + endMins)
                            app.studyController.startSession(profileId, duration)
                        }
                        app.studyController.rescheduleDailyAlarms()
                    }

                    ACTION_END_SCHEDULED -> {
                        app.studyController.stopSession()
                        app.studyController.rescheduleDailyAlarms()
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
