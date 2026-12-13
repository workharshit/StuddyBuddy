package com.studybuddy.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.studybuddy.app.MainActivity
import com.studybuddy.app.StudyBuddyApp
import com.studybuddy.app.protocol.ConnectionStatus
import com.studybuddy.app.ui.FocusBlockOverlayActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class StudyBuddyForegroundService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var usageMonitorJob: Job? = null

    companion object {
        private const val CHANNEL_ID = "studybuddy_p2p_status"
        private const val NOTIFICATION_ID = 1001

        fun start(context: Context) {
            val intent = Intent(context, StudyBuddyForegroundService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification("Searching for PC...", false, 0))

        val app = applicationContext as StudyBuddyApp
        app.p2pClient.startAutoReconnect()
        app.callMonitor.start()

        serviceScope.launch {
            combine(
                app.p2pClient.connectionStatus,
                app.p2pClient.pairedPcName,
                app.repository.prefs.snapshotFlow
            ) { status, pcName, study ->
                Triple(status, pcName, study)
            }.collect { (status, pcName, study) ->
                val statusLabel = when (status) {
                    ConnectionStatus.CONNECTED -> "Connected to ${pcName ?: "PC"}"
                    ConnectionStatus.SEARCHING -> "Searching for ${pcName ?: "PC"} on LAN..."
                    ConnectionStatus.DISCONNECTED -> "Not paired"
                }
                val rem = app.studyController.computeRemainingMinutes(study)
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIFICATION_ID, buildNotification(statusLabel, study.active, rem))
            }
        }

        usageMonitorJob = serviceScope.launch {
            val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            while (isActive) {
                delay(2_000L)
                val expired = app.repository.prefs.pruneExpiredTempUnlocks()
                if (expired.isNotEmpty()) {
                    app.studyController.syncPhoneControlToPc()
                }
                val snap = app.repository.prefs.getSnapshot()
                val shouldBlockApps = (snap.active && snap.blockAppOverlay) || snap.pcAppLockEnabled
                if (!shouldBlockApps) continue

                val blockedSet = app.repository.getBlockedAppsSnapshot().map { it.packageName }.toSet()
                if (blockedSet.isEmpty()) continue

                val fgPkg = queryForegroundPackage(usm) ?: continue
                if (fgPkg != packageName && fgPkg in blockedSet && !snap.isTemporarilyUnlocked(fgPkg)) {
                    val rem = if (snap.active) app.studyController.computeRemainingMinutes(snap) else 1
                    FocusBlockOverlayActivity.launch(this@StudyBuddyForegroundService, fgPkg, rem)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onDestroy() {
        usageMonitorJob?.cancel()
        serviceScope.cancel()
        val app = applicationContext as? StudyBuddyApp
        app?.callMonitor?.stop()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun queryForegroundPackage(usm: UsageStatsManager): String? {
        return runCatching {
            val end = System.currentTimeMillis()
            val start = end - 10_000L
            val events = usm.queryEvents(start, end)
            val event = UsageEvents.Event()
            var lastPkg: String? = null
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                    lastPkg = event.packageName
                }
            }
            lastPkg
        }.getOrNull()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "StudyBuddy P2P Bridge",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps local P2P notification bridge & Study Mode active"
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(
        connText: String,
        studyActive: Boolean,
        remainingMins: Int
    ): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val content = if (studyActive) {
            "$connText • Focus active ($remainingMins min left)"
        } else {
            connText
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentTitle("StudyBuddy Offline P2P")
            .setContentText(content)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
    }
}
