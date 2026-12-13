package com.studybuddy.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import com.studybuddy.app.crypto.KeyStoreManager
import com.studybuddy.app.data.db.StudyBuddyDatabase
import com.studybuddy.app.data.prefs.StudyPreferences
import com.studybuddy.app.data.repo.StudyBuddyRepository
import com.studybuddy.app.filter.RepeatCallerTracker
import com.studybuddy.app.protocol.MdnsDiscovery
import com.studybuddy.app.protocol.P2PClient
import com.studybuddy.app.service.CallMonitor
import com.studybuddy.app.service.StudyModeController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class StudyBuddyApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var keyStore: KeyStoreManager
        private set
    lateinit var repository: StudyBuddyRepository
        private set
    lateinit var p2pClient: P2PClient
        private set
    lateinit var repeatCallerTracker: RepeatCallerTracker
        private set
    lateinit var studyController: StudyModeController
        private set
    lateinit var callMonitor: CallMonitor
        private set

    override fun onCreate() {
        super.onCreate()
        val db = StudyBuddyDatabase.getInstance(this)
        val prefs = StudyPreferences(this)
        repository = StudyBuddyRepository(db, prefs)
        keyStore = KeyStoreManager(this)
        val mdns = MdnsDiscovery(this)
        p2pClient = P2PClient(this, keyStore, mdns)
        repeatCallerTracker = RepeatCallerTracker()
        studyController = StudyModeController(this, repository, p2pClient)
        callMonitor = CallMonitor(this, repository, repeatCallerTracker, p2pClient)

        p2pClient.onRemoteStudyState = { remote ->
            appScope.launch {
                studyController.applyRemoteState(remote)
            }
        }
        p2pClient.onTestAlertReceived = { msg ->
            showIncomingTestAlertNotification(msg)
        }
        p2pClient.onAuthenticated = {
            appScope.launch {
                studyController.syncPhoneControlToPc()
            }
        }
        p2pClient.onRemoteShortVideoRules = { rules ->
            appScope.launch {
                studyController.applyRemoteShortVideoRules(rules)
            }
        }
        p2pClient.onRemoteAppBlocked = { pkg, appName, blocked ->
            appScope.launch {
                studyController.applyRemoteAppBlocked(pkg, appName, blocked)
            }
        }
        p2pClient.onRemoteTempUnlock = { pkg, mins ->
            appScope.launch {
                studyController.applyRemoteTempUnlock(pkg, mins)
            }
        }

        if (keyStore.getPairedPc() != null) {
            p2pClient.startAutoReconnect()
        }

        appScope.launch {
            repository.seedDefaultsIfNeeded()
            studyController.restoreOrExpireSessionOnStartup()
            studyController.rescheduleDailyAlarms()
        }
    }

    private fun showIncomingTestAlertNotification(message: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "studybuddy_test_alerts"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    channelId,
                    "StudyBuddy P2P Alerts",
                    NotificationManager.IMPORTANCE_HIGH
                )
            )
        }
        val notif = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("StudyBuddy PC Ping")
            .setContentText(message)
            .setAutoCancel(true)
            .build()
        nm.notify(2002, notif)
    }
}
